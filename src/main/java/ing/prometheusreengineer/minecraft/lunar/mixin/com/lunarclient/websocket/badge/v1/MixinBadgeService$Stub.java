package ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.badge.v1;

import com.google.protobuf.RpcCallback;
import com.google.protobuf.RpcController;
import com.lunarclient.websocket.badge.v1.BadgeService;
import com.lunarclient.websocket.badge.v1.EquipBadgeRequest;
import com.lunarclient.websocket.badge.v1.EquipBadgeResponse;
import com.lunarclient.websocket.badge.v1.LoginRequest;
import com.lunarclient.websocket.badge.v1.LoginResponse;
import ing.prometheusreengineer.minecraft.lunar.util.FileUtils;
import ing.prometheusreengineer.minecraft.lunar.util.Replies;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import static ing.prometheusreengineer.minecraft.lunar.util.ServiceLog.log;

@Mixin(value = BadgeService.Stub.class, remap = false)
public class MixinBadgeService$Stub {
    @Overwrite
    public void login(RpcController rpcController, LoginRequest loginRequest, RpcCallback<LoginResponse> rpcCallback) {
        //load equipped badge from file
        int badgeId = FileUtils.readBadge();

        //create our own response
        LoginResponse response = LoginResponse.newBuilder()
                .setHasAllBadgesFlag(true)
                .setEquippedBadgeId(badgeId)
                .build();

        //let lunar handle the rest
        Replies.reply(rpcCallback, response);
        log.info("badges login: unlocked all, restored badge %d", badgeId);
    }

    @Overwrite
    public void equipBadge(RpcController rpcController, EquipBadgeRequest equipBadgeRequest, RpcCallback<EquipBadgeResponse> rpcCallback) {
        //save equipped badge to file
        FileUtils.writeBadge(equipBadgeRequest.getBadgeId());
        log.info("badge %d: equipped, saved", equipBadgeRequest.getBadgeId());
    }
}
