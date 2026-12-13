package ing.prometheusreengineer.minecraft.lunar.util;

import com.google.protobuf.RpcCallback;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** An {@link RpcCallback} that keeps what it was called with. */
public final class Capture<T> implements RpcCallback<T> {
    public final List<T> responses = new ArrayList<>();

    @Override
    public void run(T response) {
        responses.add(response);
    }

    /** The one response the callback got. */
    public T only() {
        assertEquals(1, responses.size(), "callback runs");
        return responses.get(0);
    }

    public boolean ran() {
        return !responses.isEmpty();
    }
}
