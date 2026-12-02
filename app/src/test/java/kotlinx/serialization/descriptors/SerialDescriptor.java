package kotlinx.serialization.descriptors;

public interface SerialDescriptor {
    String getSerialName();

    int getElementsCount();

    String getElementName(int index);

    SerialDescriptor getElementDescriptor(int index);
}
