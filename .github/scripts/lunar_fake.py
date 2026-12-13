#!/usr/bin/env python3
"""Lunar's backend on loopback, so Lunar Client signs in on CI with no real account.

  prepare <lunar.jar> <out>                  compile LunarFake against lunar.jar and make its certificates in <out>,
                                             once for every game of a run (CI's build job)
  start <dir> [port] [--prepared <out>]     set up <dir>/fake/ and start LunarFake in the background (port 443 by
                                             default), with what prepare made in <out> if given
  stop <dir>                                 stop it

<dir> is the data folder lunar_client.py fetched into. start:
  - compiles .github/lunar-fake/LunarFake.java against the game's lunar.jar (needs a JDK's javac on PATH or in
    JAVA_HOME) and starts it, recording what the game asks for in <dir>/fake/record.txt;
  - makes a CA and a certificate for the hosts LunarFake serves (keytool), and a copy of the game JRE's cacerts that
    trusts the CA too;
  (with --prepared, the classes and the certificate come from prepare instead: lunar.jar is the same for every
  version, and the CA's key is gone once it has signed, so only the copy of cacerts is made per game)
  - writes a hosts file sending those hosts to 127.0.0.1, with every other name the game needs resolved now: Java reads
    only that file once jdk.net.hosts.file is set;
  - writes a made-up account to <dir>/settings/game/accounts.json: random ids, a dummy token valid for a week (Lunar
    drops accounts whose token is valid for more than two), nothing from anyone's account;
  - writes the JVM arguments the game needs to <dir>/fake/jvm.args, one per line, for lunar_client.py command --jvm.

Lunar ignores its serviceOverride* properties in production builds, so the redirect is name resolution plus trust.
Port 443 on Linux needs: sudo sysctl -w net.ipv4.ip_unprivileged_port_start=443
"""
import base64
import json
import os
import shutil
import signal
import socket
import subprocess
import sys
import time
import uuid
from datetime import datetime, timedelta, timezone

HERE = os.path.dirname(os.path.abspath(__file__))
SOURCE = os.path.join(HERE, "..", "lunar-fake", "LunarFake.java")
SERVED = ["authenticator.lunarclientprod.com", "websocket.lunarclientprod.com", "api.lunarclientprod.com",
          "sessionserver.mojang.com"]
# Hosts the game may reach for real, resolved at start and left out if they don't resolve. On a clean machine Lunar
# first downloads the vanilla jar and the loader's libraries into ~/.minecraft (Mojang, Lunar's Maven cache, Maven
# Central, Fabric's and Forge's Mavens), and Fabric API from Modrinth; it doesn't start if it can't. From 26.3, authlib
# looks its endpoints up in Mojang's public discovery document before the join (which still goes to sessionserver).
PASSTHROUGH = ["textures.lunarclientcdn.com", "maven-cache.lunarclientprod.com", "cdn.modrinth.com",
               "launcher.mojang.com", "launchermeta.mojang.com", "piston-data.mojang.com", "piston-meta.mojang.com",
               "libraries.minecraft.net", "resources.download.minecraft.net", "repo1.maven.org", "maven.fabricmc.net",
               "maven.minecraftforge.net", "files.minecraftforge.net",
               "discovery.minecraftservices.com"]
PASSWORD = "prometheus"
USERNAME = "PrometheusCI"


def jdk_tool(name):
    home = os.environ.get("JAVA_HOME")
    exe = name + (".exe" if os.name == "nt" else "")
    if home and os.path.isfile(os.path.join(home, "bin", exe)):
        return os.path.join(home, "bin", exe)
    found = shutil.which(name)
    if not found:
        raise SystemExit("%s not found: set JAVA_HOME to a JDK" % name)
    return found


def run(*args):
    subprocess.run(args, check=True, stdout=subprocess.DEVNULL)


def certificates(fake):
    """A CA valid for a week, and a certificate for every served host signed by it, in server.p12."""
    keytool = jdk_tool("keytool")
    ca_store, server_store = os.path.join(fake, "ca.p12"), os.path.join(fake, "server.p12")
    ca_pem, request, server_pem = (os.path.join(fake, name) for name in ("ca.pem", "server.csr", "server.pem"))
    for path in (ca_store, server_store):
        if os.path.exists(path):
            os.remove(path)
    common = ["-storetype", "PKCS12", "-storepass", PASSWORD, "-keypass", PASSWORD]
    run(keytool, "-genkeypair", "-alias", "ca", "-keyalg", "EC", "-groupname", "secp256r1", "-validity", "7",
        "-dname", "CN=Prometheus CI fake Lunar backend", "-ext", "bc:c", "-keystore", ca_store, *common)
    run(keytool, "-exportcert", "-rfc", "-alias", "ca", "-keystore", ca_store, "-file", ca_pem, *common)
    run(keytool, "-genkeypair", "-alias", "server", "-keyalg", "EC", "-groupname", "secp256r1", "-validity", "7",
        "-dname", "CN=" + SERVED[0], "-keystore", server_store, *common)
    run(keytool, "-certreq", "-alias", "server", "-keystore", server_store, "-file", request, *common)
    run(keytool, "-gencert", "-rfc", "-alias", "ca", "-keystore", ca_store, "-infile", request, "-outfile", server_pem,
        "-validity", "7", "-ext", "san=" + ",".join("dns:" + host for host in SERVED), "-ext", "eku=serverAuth",
        *common)
    run(keytool, "-importcert", "-noprompt", "-alias", "ca", "-file", ca_pem, "-keystore", server_store, *common)
    run(keytool, "-importcert", "-noprompt", "-alias", "server", "-file", server_pem, "-keystore", server_store,
        *common)
    return ca_pem, server_store


def truststore(fake, java, ca_pem):
    """The game JRE's own CAs plus ours."""
    jre = os.path.dirname(os.path.dirname(java))
    cacerts = os.path.join(jre, "lib", "security", "cacerts")
    trust = os.path.join(fake, "trust.p12")
    shutil.copyfile(cacerts, trust)
    os.chmod(trust, 0o644)
    run(jdk_tool("keytool"), "-importcert", "-noprompt", "-alias", "prometheus-ci", "-file", ca_pem,
        "-keystore", trust, "-storepass", "changeit")
    return trust


def hosts_file(fake):
    lines = ["127.0.0.1 localhost"]
    lines += ["127.0.0.1 " + host for host in SERVED]
    try:
        lines.append("127.0.0.1 " + socket.gethostname())
    except OSError:
        pass
    for host in PASSTHROUGH:
        try:
            lines.append("%s %s" % (socket.gethostbyname(host), host))
        except OSError:
            print("not resolved, left out: " + host)
    path = os.path.join(fake, "hosts")
    with open(path, "w") as out:
        out.write("\n".join(lines) + "\n")
    return path


def account(root):
    """A made-up Xbox account, active, with a dummy JWT that expires in a week."""
    local_id, profile_id, remote_id = (uuid.uuid4().hex for _ in range(3))
    expires = datetime.now(timezone.utc) + timedelta(days=7)

    def part(value):
        return base64.urlsafe_b64encode(json.dumps(value).encode()).decode().rstrip("=")

    token = "%s.%s." % (part({"alg": "none", "typ": "JWT"}),
                        part({"sub": "prometheus-ci", "iat": int(time.time()), "exp": int(expires.timestamp())}))
    entry = {
        "accessToken": token, "accessTokenExpiresAt": expires.strftime("%Y-%m-%dT%H:%M:%S.000Z"),
        "eligibleForMigration": False, "hasMultipleProfiles": False, "legacy": False, "persistent": True,
        "localId": local_id, "refreshToken": "prometheus-ci", "remoteId": remote_id,
        "minecraftProfile": {"id": profile_id, "name": USERNAME}, "type": "Xbox", "username": USERNAME,
    }
    folder = os.path.join(root, "settings", "game")
    os.makedirs(folder, exist_ok=True)
    with open(os.path.join(folder, "accounts.json"), "w") as out:
        json.dump({"activeAccountLocalId": local_id, "accounts": {local_id: entry}}, out, indent=1)
    return profile_id


def compile_fake(fake, multiver):
    classes = os.path.join(fake, "classes")
    shutil.rmtree(classes, ignore_errors=True)
    lunar = os.path.join(multiver, "lunar.jar")
    run(jdk_tool("javac"), "--release", "17", "-nowarn", "-cp", lunar, "-d", classes, SOURCE)
    return os.pathsep.join([classes, lunar])


def prepare(lunar_jar, out):
    """What start needs that's the same for every game: LunarFake's classes and the served hosts' certificate."""
    os.makedirs(out, exist_ok=True)
    shutil.copyfile(lunar_jar, os.path.join(out, "lunar.jar"))
    compile_fake(out, out)
    os.remove(os.path.join(out, "lunar.jar"))
    certificates(out)
    # the CA has signed the certificate: nothing needs its key, so it goes, and with it the power to sign another
    for name in ("ca.p12", "server.csr", "server.pem"):
        os.remove(os.path.join(out, name))
    print("LunarFake prepared in %s" % out)


def start(root, port, prepared=None):
    root = os.path.abspath(root)
    with open(os.path.join(root, "launch.json")) as source:
        game_java = json.load(source)["prometheus"]["java"]
    fake = os.path.join(root, "fake")
    stop(root)
    os.makedirs(fake, exist_ok=True)

    multiver = os.path.join(root, "offline", "multiver")
    if prepared:
        classes = os.path.join(fake, "classes")
        shutil.rmtree(classes, ignore_errors=True)
        shutil.copytree(os.path.join(prepared, "classes"), classes)
        class_path = os.pathsep.join([classes, os.path.join(multiver, "lunar.jar")])
        ca_pem, server_store = os.path.join(fake, "ca.pem"), os.path.join(fake, "server.p12")
        for path in (ca_pem, server_store):
            shutil.copyfile(os.path.join(prepared, os.path.basename(path)), path)
    else:
        class_path = compile_fake(fake, multiver)
        ca_pem, server_store = certificates(fake)
    trust = truststore(fake, game_java, ca_pem)
    hosts = hosts_file(fake)
    profile = account(root)

    record = os.path.join(fake, "record.txt")
    log = open(os.path.join(fake, "fake.log"), "w")
    flags = {"creationflags": subprocess.CREATE_NEW_PROCESS_GROUP} if os.name == "nt" else {"start_new_session": True}
    process = subprocess.Popen([jdk_tool("java"), "-cp", class_path, "LunarFake", str(port), server_store, PASSWORD,
                                record], stdout=log, stderr=subprocess.STDOUT, **flags)
    with open(os.path.join(fake, "fake.pid"), "w") as out:
        out.write(str(process.pid))
    for _ in range(120):
        if process.poll() is not None:
            break
        try:
            socket.create_connection(("127.0.0.1", port), timeout=1).close()
            break
        except OSError:
            time.sleep(0.5)
    else:
        process.kill()
    if process.poll() is not None:
        log.close()
        with open(os.path.join(fake, "fake.log")) as output:
            sys.stderr.write(output.read())
        raise SystemExit("LunarFake didn't start")

    with open(os.path.join(fake, "jvm.args"), "w") as out:
        out.write("\n".join([
            "-Djdk.net.hosts.file=" + hosts,
            "-Djavax.net.ssl.trustStore=" + trust,
            "-Djavax.net.ssl.trustStorePassword=changeit",
            "-Djavax.net.ssl.trustStoreType=PKCS12",
        ]) + "\n")
    print("LunarFake on 127.0.0.1:%d as %s (%s); record: %s" % (port, USERNAME, profile, record))


def stop(root):
    pid_file = os.path.join(os.path.abspath(root), "fake", "fake.pid")
    if not os.path.exists(pid_file):
        return
    with open(pid_file) as source:
        pid = int(source.read().strip())
    try:
        if os.name == "nt":
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(pid)], stdout=subprocess.DEVNULL,
                           stderr=subprocess.DEVNULL)
        else:
            os.kill(pid, signal.SIGTERM)
    except OSError:
        pass
    os.remove(pid_file)


def main(argv):
    prepared = None
    if "--prepared" in argv:
        at = argv.index("--prepared")
        if at + 1 >= len(argv):
            raise SystemExit(__doc__)
        prepared = argv[at + 1]
        argv = argv[:at] + argv[at + 2:]
    if len(argv) == 3 and argv[0] == "prepare" and prepared is None:
        prepare(argv[1], argv[2])
    elif 2 <= len(argv) <= 3 and argv[0] == "start":
        start(argv[1], int(argv[2]) if len(argv) > 2 else 443, prepared)
    elif len(argv) == 2 and argv[0] == "stop":
        stop(argv[1])
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
