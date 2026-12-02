package kotlinx.serialization.json.internal;

import java.util.function.Supplier;
import kotlinx.serialization.DeserializationStrategy;

public final class StreamingJsonDecoder {
    /** What the decoder "decodes" for the next call. */
    public Supplier<Object> next = () -> null;

    public <T> T decodeSerializableValue(DeserializationStrategy<? extends T> strategy) {
        @SuppressWarnings("unchecked")
        T value = (T) next.get();
        return value;
    }
}
