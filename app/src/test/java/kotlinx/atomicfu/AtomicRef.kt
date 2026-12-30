package kotlinx.atomicfu

/** atomicfu's box, as far as [value] goes. */
class AtomicRef(@Volatile var value: Any?)
