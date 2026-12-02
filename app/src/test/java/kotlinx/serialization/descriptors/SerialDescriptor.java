package kotlinx.serialization.descriptors;

public interface SerialDescriptor {
    String getSerialName();

    int getElementIndex(String name);

    SerialDescriptor getElementDescriptor(int index);
}
