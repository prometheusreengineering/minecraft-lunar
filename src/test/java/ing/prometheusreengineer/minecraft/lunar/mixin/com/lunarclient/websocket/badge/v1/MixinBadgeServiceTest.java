package ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.badge.v1;

import com.lunarclient.websocket.badge.v1.EquipBadgeRequest;
import com.lunarclient.websocket.badge.v1.EquipBadgeResponse;
import com.lunarclient.websocket.badge.v1.LoginRequest;
import com.lunarclient.websocket.badge.v1.LoginResponse;
import ing.prometheusreengineer.minecraft.lunar.util.Capture;
import ing.prometheusreengineer.minecraft.lunar.util.FileUtils;
import ing.prometheusreengineer.minecraft.lunar.util.Saves;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class MixinBadgeServiceTest {
    private final MixinBadgeService$Stub stub = new MixinBadgeService$Stub();

    @BeforeEach
    void reset() throws IOException {
        Saves.reset();
    }

    private LoginResponse login() {
        Capture<LoginResponse> callback = new Capture<>();
        stub.login(null, LoginRequest.getDefaultInstance(), callback);
        return callback.only();
    }

    @Test
    void loginUnlocksEveryBadgeWithNoneEquippedAtFirst() {
        LoginResponse response = login();
        assertTrue(response.getHasAllBadgesFlag());
        assertEquals(-1, response.getEquippedBadgeId());
        assertEquals(0, response.getOwnedBadgesCount());
    }

    @Test
    void anEquippedBadgeIsSavedWithoutAReplyAndRestoredAtLogin() {
        Capture<EquipBadgeResponse> callback = new Capture<>();
        stub.equipBadge(null, EquipBadgeRequest.newBuilder().setBadgeId(12).build(), callback);

        assertFalse(callback.ran());
        assertEquals(12, FileUtils.readBadge());
        assertEquals(12, login().getEquippedBadgeId());
    }
}
