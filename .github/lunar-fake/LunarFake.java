import com.google.protobuf.ByteString;
import com.lunarclient.authenticator.v1.AuthSuccessMessage;
import com.lunarclient.authenticator.v1.ClientboundWebSocketMessage;
import com.lunarclient.authenticator.v1.EncryptionRequestMessage;
import com.lunarclient.authenticator.v1.EncryptionResponseMessage;
import com.lunarclient.authenticator.v1.ServerboundWebSocketMessage;
import com.lunarclient.websocket.handshake.v1.Handshake;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

/**
 * Lunar's backend on loopback, for CI: just enough of it for a game with a made-up account to sign in, so nothing
 * needs a real Minecraft or Lunar account.
 *
 * <p>The game resolves the hosts below to 127.0.0.1 (a {@code jdk.net.hosts.file}) and trusts this server's CA, so
 * one TLS listener on port 443 serves them all, told apart by the {@code Host} header:
 * <ul>
 *   <li>{@code authenticator.lunarclientprod.com}: Hello, EncryptionRequest, EncryptionResponse, AuthSuccess, with a
 *       JWT this server makes up. Nothing is checked with Mojang.
 *   <li>{@code sessionserver.mojang.com}: the game's {@code join} call, made between those messages, answered 204.
 *   <li>{@code websocket.lunarclientprod.com}: Lunar's RPC websocket. It's accepted and every RPC is recorded, but
 *       none is answered: the patch answers the ones it handles itself, so those never arrive here.
 *   <li>anything else: 404, recorded.
 * </ul>
 *
 * <p>Compiled and run with Lunar's jar on the class path, for its protobuf messages. Usage:
 * {@code LunarFake <port> <keystore.p12> <password> <record file>}. Each line of the record file is one event:
 * {@code auth hello}, {@code auth success}, {@code auth fail <reason>}, {@code join}, {@code handshake},
 * {@code rpc <service> <method>}, {@code http <status> <method> <host><path>}.
 */
public final class LunarFake {
    private static final String AUTHENTICATOR = "authenticator.lunarclientprod.com";
    private static final String WEBSOCKET = "websocket.lunarclientprod.com";
    private static final String SESSION = "sessionserver.mojang.com";
    private static final String WEBSOCKET_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    // The JWT's exp claim, read as an int by Lunar: 2033, well past any CI run.
    private static final long JWT_EXPIRY = 2_000_000_000L;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static Path record;

    private LunarFake() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            System.err.println("usage: LunarFake <port> <keystore.p12> <password> <record file>");
            System.exit(2);
        }
        int port = Integer.parseInt(args[0]);
        char[] password = args[2].toCharArray();
        record = Path.of(args[3]);
        Files.write(record, new byte[0]);

        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(args[1])) {
            keys.load(in, password);
        }
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keys, password);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(managers.getKeyManagers(), null, null);

        SSLServerSocket server = (SSLServerSocket) tls.getServerSocketFactory().createServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
        System.out.println("LunarFake listening on 127.0.0.1:" + port);
        System.out.flush();
        while (true) {
            Socket socket = server.accept();
            Thread thread = new Thread(() -> serve(socket), "LunarFake " + socket.getPort());
            thread.setDaemon(true);
            thread.start();
        }
    }

    private static void serve(Socket socket) {
        try (Socket s = socket) {
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            String[] request = readLine(in).split(" ");
            if (request.length < 2) {
                return;
            }
            Map<String, String> headers = new LinkedHashMap<>();
            for (String line = readLine(in); !line.isEmpty(); line = readLine(in)) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
                }
            }
            String host = headers.getOrDefault("host", "").replaceFirst(":\\d+$", "").toLowerCase(Locale.ROOT);
            String method = request[0];
            String path = request[1];

            if ("websocket".equalsIgnoreCase(headers.get("upgrade"))) {
                String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                        .digest((headers.get("sec-websocket-key") + WEBSOCKET_GUID).getBytes(StandardCharsets.US_ASCII)));
                if (!host.equals(AUTHENTICATOR) && !host.equals(WEBSOCKET)) {
                    respond(out, 404, "upgrade " + method, host + path);
                    return;
                }
                out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                        + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.flush();
                WebSocket ws = new WebSocket(in, out);
                if (host.equals(AUTHENTICATOR)) {
                    authenticate(ws);
                } else {
                    assets(ws);
                }
                return;
            }

            String length = headers.get("content-length");
            if (length != null) {
                in.readNBytes(Integer.parseInt(length));
            }
            if (host.equals(SESSION) && method.equals("POST") && path.startsWith("/session/minecraft/join")) {
                record("join");
                out.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
            } else {
                respond(out, 404, method, host + path);
            }
        } catch (EOFException e) {
            // the client hung up
        } catch (Exception e) {
            record("error " + e);
        }
    }

    private static void respond(OutputStream out, int status, String method, String target) throws IOException {
        record("http " + status + " " + method + " " + target);
        out.write(("HTTP/1.1 " + status + " Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    /** Lunar's authenticator, with a key pair made for each connection and a JWT made up here. */
    private static void authenticate(WebSocket ws) throws Exception {
        ServerboundWebSocketMessage hello = ServerboundWebSocketMessage.parseFrom(ws.read());
        if (!hello.hasHello()) {
            record("auth unexpected " + hello.getContentsCase());
            return;
        }
        record("auth hello");

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(1024);
        KeyPair pair = generator.generateKeyPair();
        byte[] nonce = new byte[4];
        RANDOM.nextBytes(nonce);
        ws.send(ClientboundWebSocketMessage.newBuilder()
                .setEncryptionRequest(EncryptionRequestMessage.newBuilder()
                        .setPublicKey(ByteString.copyFrom(pair.getPublic().getEncoded()))
                        .setRandomBytes(ByteString.copyFrom(nonce)))
                .build().toByteArray());

        ServerboundWebSocketMessage answer = ServerboundWebSocketMessage.parseFrom(ws.read());
        if (answer.hasEncryptionFail()) {
            record("auth fail " + answer.getEncryptionFail().getReason());
            return;
        }
        if (!answer.hasEncryptionResponse()) {
            record("auth unexpected " + answer.getContentsCase());
            return;
        }
        EncryptionResponseMessage response = answer.getEncryptionResponse();
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.DECRYPT_MODE, pair.getPrivate());
        byte[] secret = rsa.doFinal(response.getSecretKey().toByteArray());
        rsa.init(Cipher.DECRYPT_MODE, pair.getPrivate());
        if (!Arrays.equals(nonce, rsa.doFinal(response.getPublicKey().toByteArray()))) {
            record("auth fail the random bytes came back wrong");
            return;
        }

        byte[] iv = new byte[12];
        RANDOM.nextBytes(iv);
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(secret, "AES"), new GCMParameterSpec(128, iv));
        byte[] sealed = aes.doFinal(jwt().getBytes(StandardCharsets.UTF_8));
        byte[] encrypted = new byte[iv.length + sealed.length];
        System.arraycopy(iv, 0, encrypted, 0, iv.length);
        System.arraycopy(sealed, 0, encrypted, iv.length, sealed.length);
        ws.send(ClientboundWebSocketMessage.newBuilder()
                .setAuthSuccess(AuthSuccessMessage.newBuilder().setEncryptedJwt(ByteString.copyFrom(encrypted)))
                .build().toByteArray());
        record("auth success");
        // Lunar closes the connection once it has the JWT.
        try {
            while (true) {
                ws.read();
            }
        } catch (EOFException e) {
            // closed
        }
    }

    /** An unsigned JWT: Lunar only reads its exp claim. */
    private static String jwt() {
        Base64.Encoder url = Base64.getUrlEncoder().withoutPadding();
        return url.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8)) + "."
                + url.encodeToString(("{\"sub\":\"prometheus-ci\",\"exp\":" + JWT_EXPIRY + "}").getBytes(StandardCharsets.UTF_8))
                + ".";
    }

    /** Lunar's RPC websocket: the handshake, then RPCs, all recorded and none answered. */
    private static void assets(WebSocket ws) throws Exception {
        Handshake.parseFrom(ws.read());
        record("handshake");
        try {
            while (true) {
                com.lunarclient.websocket.protocol.v1.ServerboundWebSocketMessage rpc =
                        com.lunarclient.websocket.protocol.v1.ServerboundWebSocketMessage.parseFrom(ws.read());
                record("rpc " + rpc.getService() + " " + rpc.getMethod());
            }
        } catch (EOFException e) {
            record("websocket closed");
        }
    }

    private static synchronized void record(String event) {
        try {
            Files.write(record, (event + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        } catch (IOException e) {
            e.printStackTrace();
        }
        PrintStream out = System.out;
        out.println(event);
        out.flush();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        for (int b = in.read(); b != '\n'; b = in.read()) {
            if (b < 0) {
                throw new EOFException();
            }
            if (b != '\r') {
                line.write(b);
            }
        }
        return line.toString(StandardCharsets.ISO_8859_1);
    }

    /** The server side of RFC 6455, binary messages only. */
    private static final class WebSocket {
        private final InputStream in;
        private final OutputStream out;

        WebSocket(InputStream in, OutputStream out) {
            this.in = in;
            this.out = out;
        }

        /** The next data message, answering pings on the way; EOFException once the client closes. */
        byte[] read() throws IOException {
            ByteArrayOutputStream message = new ByteArrayOutputStream();
            while (true) {
                int first = readByte();
                int second = readByte();
                int opcode = first & 0x0F;
                long length = second & 0x7F;
                if (length == 126) {
                    length = (readByte() << 8) | readByte();
                } else if (length == 127) {
                    length = 0;
                    for (int i = 0; i < 8; i++) {
                        length = (length << 8) | readByte();
                    }
                }
                byte[] mask = (second & 0x80) != 0 ? in.readNBytes(4) : null;
                byte[] payload = in.readNBytes((int) length);
                if (payload.length != length) {
                    throw new EOFException();
                }
                if (mask != null) {
                    for (int i = 0; i < payload.length; i++) {
                        payload[i] ^= mask[i & 3];
                    }
                }
                switch (opcode) {
                    case 0x8: // close
                        frame(0x8, payload);
                        throw new EOFException();
                    case 0x9: // ping
                        frame(0xA, payload);
                        continue;
                    case 0xA: // pong
                        continue;
                    default:
                        message.write(payload);
                        if ((first & 0x80) != 0) {
                            return message.toByteArray();
                        }
                }
            }
        }

        void send(byte[] payload) throws IOException {
            frame(0x2, payload);
        }

        private synchronized void frame(int opcode, byte[] payload) throws IOException {
            ByteArrayOutputStream frame = new ByteArrayOutputStream();
            frame.write(0x80 | opcode);
            if (payload.length < 126) {
                frame.write(payload.length);
            } else if (payload.length < 65536) {
                frame.write(126);
                frame.write(payload.length >>> 8);
                frame.write(payload.length);
            } else {
                frame.write(127);
                for (int i = 7; i >= 0; i--) {
                    frame.write((int) ((long) payload.length >>> (8 * i)));
                }
            }
            frame.write(payload);
            out.write(frame.toByteArray());
            out.flush();
        }

        private int readByte() throws IOException {
            int b = in.read();
            if (b < 0) {
                throw new EOFException();
            }
            return b;
        }
    }
}
