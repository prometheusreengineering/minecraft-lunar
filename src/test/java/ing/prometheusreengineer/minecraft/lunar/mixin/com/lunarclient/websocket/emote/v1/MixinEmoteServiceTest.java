package ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.emote.v1;

import com.lunarclient.websocket.emote.v1.EquippedEmote;
import com.lunarclient.websocket.emote.v1.LoginRequest;
import com.lunarclient.websocket.emote.v1.LoginResponse;
import com.lunarclient.websocket.emote.v1.UpdateEquippedEmotesRequest;
import com.lunarclient.websocket.emote.v1.UpdateEquippedEmotesResponse;
import com.lunarclient.websocket.emote.v1.UseEmoteRequest;
import com.lunarclient.websocket.emote.v1.UseEmoteResponse;
import ing.prometheusreengineer.minecraft.lunar.util.Capture;
import ing.prometheusreengineer.minecraft.lunar.util.FileUtils;
import ing.prometheusreengineer.minecraft.lunar.util.Saves;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MixinEmoteServiceTest {
    private final MixinEmoteService$Stub stub = new MixinEmoteService$Stub();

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
    void loginUnlocksEveryEmoteWithNoneEquippedAtFirst() {
        LoginResponse response = login();
        assertTrue(response.getHasAllEmotesFlag());
        assertEquals(0, response.getEquippedEmotesCount());
        assertEquals(0, response.getOwnedEmotesCount());
    }

    @Test
    void equippedEmotesAreSavedWithoutAReplyAndRestoredAtLogin() {
        List<EquippedEmote> emotes = Arrays.asList(
                EquippedEmote.newBuilder().setEmoteId(3).setSlotNumber(0).build(),
                EquippedEmote.newBuilder().setEmoteId(8).setSlotNumber(1).build());
        Capture<UpdateEquippedEmotesResponse> callback = new Capture<>();
        stub.updateEquippedEmotes(null, UpdateEquippedEmotesRequest.newBuilder().addAllEquippedEmotes(emotes).build(), callback);

        assertFalse(callback.ran());
        assertEquals(emotes, FileUtils.readEquippedEmotes());
        assertEquals(emotes, login().getEquippedEmotesList());
    }

    @Test
    void anyEmoteMayBeUsed() {
        Capture<UseEmoteResponse> callback = new Capture<>();
        stub.useEmote(null, UseEmoteRequest.newBuilder().setEmoteId(99).build(), callback);
        assertEquals(UseEmoteResponse.Status.STATUS_OK, callback.only().getStatus());
    }
}
