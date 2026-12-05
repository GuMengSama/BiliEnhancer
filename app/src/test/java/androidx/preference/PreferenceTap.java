package androidx.preference;

/** Stands in for the host's click listener, which R8 renamed: neither the type nor the method keeps a readable name. */
public interface PreferenceTap {
    boolean a(Preference preference);
}
