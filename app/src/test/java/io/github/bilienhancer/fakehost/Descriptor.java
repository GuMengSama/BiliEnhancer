package io.github.bilienhancer.fakehost;

/** Same field layout as the host's obfuscated method descriptor: package, service, method come first. */
public final class Descriptor {
    public final String a;
    public final String b;
    public final String c;
    public final Object d = new Object();
    public final String e;
    public final String f;
    public final String g;
    public final Object h = new Object();
    public final String i;
    public final String j;
    public final String k;

    public Descriptor(String pkg, String service, String method) {
        this.a = pkg;
        this.b = service;
        this.c = method;
        this.e = pkg + "." + method + "Req";
        this.f = "com.bapis." + pkg + "." + method + "Req";
        this.g = "BAPI" + method + "Req";
        this.i = pkg + "." + method + "Reply";
        this.j = "com.bapis." + pkg + "." + method + "Reply";
        this.k = "BAPI" + method + "Reply";
    }
}
