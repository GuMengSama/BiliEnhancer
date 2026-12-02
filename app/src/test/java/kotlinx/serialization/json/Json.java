package kotlinx.serialization.json;

import kotlinx.serialization.DeserializationStrategy;

public class Json {
    @SuppressWarnings("unchecked")
    public <T> T decodeFromString(DeserializationStrategy<? extends T> strategy, String text) {
        return (T) text;
    }
}
