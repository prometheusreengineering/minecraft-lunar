package studio.dreamys.prometheus.lunar.mixin.com.lunarclient.websocket.spray.v1;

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
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import studio.dreamys.prometheus.lunar.util.FileUtils;

import java.util.List;
import java.util.logging.Level;

import static studio.dreamys.prometheus.lunar.util.FileUtils.logger;

@Mixin(value = SprayService.Stub.class, remap = false)
public class MixinSprayService$Stub {
    @Overwrite
    public void login(RpcController rpcController, LoginRequest loginRequest, RpcCallback<LoginResponse> rpcCallback) {
        logger.log(Level.INFO, "Patched spray service login request.");

        //load saved equipped sprays from file
        List<EquippedSpray> equippedSprays = FileUtils.readEquippedSprays();

        //create our own response
        LoginResponse response = LoginResponse.newBuilder()
                .setHasAllSpraysFlag(true)
                .addAllEquippedSprays(equippedSprays)
                .build();

        //let lunar handle the rest
        rpcCallback.run(response);
    }

    @Overwrite
    public void useSpray(RpcController rpcController, UseSprayRequest useSprayRequest, RpcCallback<UseSprayResponse> rpcCallback) {
        logger.log(Level.INFO, "Patched spray service use spray request.");

        //create our own response
        UseSprayResponse response = UseSprayResponse.newBuilder()
                .setStatus(UseSprayResponse.Status.STATUS_OK)
                .build();

        //let lunar handle the rest
        rpcCallback.run(response);
    }

    @Overwrite
    public void updateEquippedSprays(RpcController rpcController, UpdateEquippedSpraysRequest updateEquippedSpraysRequest, RpcCallback<UpdateEquippedSpraysResponse> rpcCallback) {
        logger.log(Level.INFO, "Patched spray service update equipped sprays request.");

        //save equipped sprays to file
        FileUtils.writeEquippedSprays(updateEquippedSpraysRequest.getEquippedSpraysList());
    }
}
