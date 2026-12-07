package ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.spray.v1;

import com.google.protobuf.RpcCallback;
import com.google.protobuf.RpcController;
import com.lunarclient.websocket.spray.v1.EquippedSpray;
import com.lunarclient.websocket.spray.v1.LoginRequest;
import com.lunarclient.websocket.spray.v1.LoginResponse;
import com.lunarclient.websocket.spray.v1.SprayService;
import com.lunarclient.websocket.spray.v1.UpdateEquippedSpraysRequest;
import com.lunarclient.websocket.spray.v1.UpdateEquippedSpraysResponse;
import com.lunarclient.websocket.spray.v1.UseSprayRequest;
import com.lunarclient.websocket.spray.v1.UseSprayResponse;
import ing.prometheusreengineer.minecraft.lunar.util.FileUtils;
import ing.prometheusreengineer.minecraft.lunar.util.Replies;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.util.List;

import static ing.prometheusreengineer.minecraft.lunar.util.ServiceLog.log;

@Mixin(value = SprayService.Stub.class, remap = false)
public class MixinSprayService$Stub {
    @Overwrite
    public void login(RpcController rpcController, LoginRequest loginRequest, RpcCallback<LoginResponse> rpcCallback) {
        //load saved equipped sprays from file
        List<EquippedSpray> equippedSprays = FileUtils.readEquippedSprays();

        //create our own response
        LoginResponse response = LoginResponse.newBuilder()
                .setHasAllSpraysFlag(true)
                .addAllEquippedSprays(equippedSprays)
                .build();

        //let lunar handle the rest
        Replies.reply(rpcCallback, response);
        log.info("sprays login: unlocked all, restored %d equipped spray(s)", equippedSprays.size());
    }

    @Overwrite
    public void useSpray(RpcController rpcController, UseSprayRequest useSprayRequest, RpcCallback<UseSprayResponse> rpcCallback) {
        //create our own response
        UseSprayResponse response = UseSprayResponse.newBuilder()
                .setStatus(UseSprayResponse.Status.STATUS_OK)
                .build();

        //let lunar handle the rest
        Replies.reply(rpcCallback, response);
        log.info("spray %d: used, allowed", useSprayRequest.getSprayId());
    }

    @Overwrite
    public void updateEquippedSprays(RpcController rpcController, UpdateEquippedSpraysRequest updateEquippedSpraysRequest, RpcCallback<UpdateEquippedSpraysResponse> rpcCallback) {
        //save equipped sprays to file
        FileUtils.writeEquippedSprays(updateEquippedSpraysRequest.getEquippedSpraysList());
        log.info("equipped sprays: %d saved", updateEquippedSpraysRequest.getEquippedSpraysCount());
    }
}
