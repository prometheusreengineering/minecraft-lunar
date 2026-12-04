package studio.dreamys.prometheus.lunar.mixin.com.lunarclient.websocket.emote.v1;

import com.google.protobuf.RpcCallback;
import com.google.protobuf.RpcController;
import com.lunarclient.websocket.emote.v1.EmoteService;
import com.lunarclient.websocket.emote.v1.EquippedEmote;
import com.lunarclient.websocket.emote.v1.LoginRequest;
import com.lunarclient.websocket.emote.v1.LoginResponse;
import com.lunarclient.websocket.emote.v1.UpdateEquippedEmotesRequest;
import com.lunarclient.websocket.emote.v1.UpdateEquippedEmotesResponse;
import com.lunarclient.websocket.emote.v1.UseEmoteRequest;
import com.lunarclient.websocket.emote.v1.UseEmoteResponse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import studio.dreamys.prometheus.lunar.util.FileUtils;

import java.util.List;
import java.util.logging.Level;

import static studio.dreamys.prometheus.lunar.util.FileUtils.logger;

@Mixin(value = EmoteService.Stub.class, remap = false)
public class MixinEmoteService$Stub {
    @Overwrite
    public void login(RpcController rpcController, LoginRequest loginRequest, RpcCallback<LoginResponse> rpcCallback) {
        logger.log(Level.INFO, "Patched emote service login request.");

        //load saved equipped emotes from file
        List<EquippedEmote> equippedEmotes = FileUtils.readEquippedEmotes();

        //create our own response
        LoginResponse response = LoginResponse.newBuilder()
                .setHasAllEmotesFlag(true)
                .addAllEquippedEmotes(equippedEmotes)
                .build();

        //let lunar handle the rest
        rpcCallback.run(response);
    }

    @Overwrite
    public void useEmote(RpcController rpcController, UseEmoteRequest useEmoteRequest, RpcCallback<UseEmoteResponse> rpcCallback) {
        logger.log(Level.INFO, "Patched emote service use emote request.");

        //create our own response
        UseEmoteResponse response = UseEmoteResponse.newBuilder()
                .setStatus(UseEmoteResponse.Status.STATUS_OK)
                .build();

        //let lunar handle the rest
        rpcCallback.run(response);
    }

    @Overwrite
    public void updateEquippedEmotes(RpcController rpcController, UpdateEquippedEmotesRequest updateEquippedEmotesRequest, RpcCallback<UpdateEquippedEmotesResponse> rpcCallback) {
        logger.log(Level.INFO, "Patched emote service update equipped emotes request.");

        //save equipped emotes to file
        FileUtils.writeEquippedEmotes(updateEquippedEmotesRequest.getEquippedEmotesList());
    }
}
