package ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.emote.v1;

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
import ing.prometheusreengineer.minecraft.lunar.util.FileUtils;
import ing.prometheusreengineer.minecraft.lunar.util.Replies;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.util.List;

import static ing.prometheusreengineer.minecraft.lunar.util.ServiceLog.log;

@Mixin(value = EmoteService.Stub.class, remap = false)
public class MixinEmoteService$Stub {
    @Overwrite
    public void login(RpcController rpcController, LoginRequest loginRequest, RpcCallback<LoginResponse> rpcCallback) {
        //load saved equipped emotes from file
        List<EquippedEmote> equippedEmotes = FileUtils.readEquippedEmotes();

        //create our own response
        LoginResponse response = LoginResponse.newBuilder()
                .setHasAllEmotesFlag(true)
                .addAllEquippedEmotes(equippedEmotes)
                .build();

        //let lunar handle the rest
        Replies.reply(rpcCallback, response);
        log.info("emotes login: unlocked all, restored %d equipped emote(s)", equippedEmotes.size());
    }

    @Overwrite
    public void useEmote(RpcController rpcController, UseEmoteRequest useEmoteRequest, RpcCallback<UseEmoteResponse> rpcCallback) {
        //create our own response
        UseEmoteResponse response = UseEmoteResponse.newBuilder()
                .setStatus(UseEmoteResponse.Status.STATUS_OK)
                .build();

        //let lunar handle the rest
        Replies.reply(rpcCallback, response);
        log.info("emote %d: used, allowed", useEmoteRequest.getEmoteId());
    }

    @Overwrite
    public void updateEquippedEmotes(RpcController rpcController, UpdateEquippedEmotesRequest updateEquippedEmotesRequest, RpcCallback<UpdateEquippedEmotesResponse> rpcCallback) {
        //save equipped emotes to file
        FileUtils.writeEquippedEmotes(updateEquippedEmotesRequest.getEquippedEmotesList());
        log.info("equipped emotes: %d saved", updateEquippedEmotesRequest.getEquippedEmotesCount());
    }
}
