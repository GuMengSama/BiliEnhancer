package io.github.bilienhancer.core

private const val LIB_BILI = "com.bilibili.nativelibrary.LibBili"

/**
 * `LibBili.d` starts libbili.so's security-defend thread, which probes sockets with `select`. Once Bilibili holds over
 * 1024 fds, which it does within minutes, `FD_SET` writes past its fd_set and the stack check aborts the process.
 * Not starting the thread is the only fix the module can make, so it has no switch.
 */
internal val securityDefend = Feature(
    key = Features.SECURITY_DEFEND,
    title = "修复安全检测线程崩溃",
    summary = "不启动 libbili 的安全检测线程，避免打开文件过多时整个应用崩溃重启。",
    category = Category.STARTUP,
    alwaysOn = true,
    needsRestart = true,
    rules = listOf(
        Rule.Method(MethodRef(LIB_BILI, "d", listOf("long", "com.bilibili.nativelibrary.Rt"))) { Outcome.Return(null) },
    ),
)
