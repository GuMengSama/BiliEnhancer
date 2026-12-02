package kotlinx.serialization;

import kotlinx.serialization.descriptors.SerialDescriptor;

public interface DeserializationStrategy<T> {
    SerialDescriptor getDescriptor();
}
