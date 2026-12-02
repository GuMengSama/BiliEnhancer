package kotlinx.serialization.json;

import kotlinx.serialization.DeserializationStrategy;

public class Json {
    /** "Decodes" to the text it was given, so tests see what the host would have parsed. */
    @SuppressWarnings("unchecked")
    public <T> T decodeFromString(DeserializationStrategy<? extends T> strategy, String text) {
        return (T) text;
    }
}
