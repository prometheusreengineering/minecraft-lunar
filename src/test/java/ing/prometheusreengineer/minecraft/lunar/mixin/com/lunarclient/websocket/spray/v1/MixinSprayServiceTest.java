package ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.spray.v1;

import com.lunarclient.websocket.spray.v1.EquippedSpray;
import com.lunarclient.websocket.spray.v1.LoginRequest;
import com.lunarclient.websocket.spray.v1.LoginResponse;
import com.lunarclient.websocket.spray.v1.UpdateEquippedSpraysRequest;
import com.lunarclient.websocket.spray.v1.UpdateEquippedSpraysResponse;
import com.lunarclient.websocket.spray.v1.UseSprayRequest;
import com.lunarclient.websocket.spray.v1.UseSprayResponse;
import ing.prometheusreengineer.minecraft.lunar.util.Capture;
import ing.prometheusreengineer.minecraft.lunar.util.FileUtils;
import ing.prometheusreengineer.minecraft.lunar.util.Saves;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MixinSprayServiceTest {
    private final MixinSprayService$Stub stub = new MixinSprayService$Stub();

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
    void loginUnlocksEverySprayWithNoneEquippedAtFirst() {
        LoginResponse response = login();
        assertTrue(response.getHasAllSpraysFlag());
        assertEquals(0, response.getEquippedSpraysCount());
    }

    @Test
    void equippedSpraysAreSavedWithoutAReplyAndRestoredAtLogin() {
        List<EquippedSpray> sprays = Arrays.asList(
                EquippedSpray.newBuilder().setSprayId(2).setSlotNumber(0).build(),
                EquippedSpray.newBuilder().setSprayId(7).setSlotNumber(1).build());
        Capture<UpdateEquippedSpraysResponse> callback = new Capture<>();
        stub.updateEquippedSprays(null, UpdateEquippedSpraysRequest.newBuilder().addAllEquippedSprays(sprays).build(), callback);

        assertFalse(callback.ran());
        assertEquals(sprays, FileUtils.readEquippedSprays());
        assertEquals(sprays, login().getEquippedSpraysList());
    }

    @Test
    void anySprayMayBeUsed() {
        Capture<UseSprayResponse> callback = new Capture<>();
        stub.useSpray(null, UseSprayRequest.newBuilder().setSprayId(42).build(), callback);
        assertEquals(UseSprayResponse.Status.STATUS_OK, callback.only().getStatus());
    }
}
