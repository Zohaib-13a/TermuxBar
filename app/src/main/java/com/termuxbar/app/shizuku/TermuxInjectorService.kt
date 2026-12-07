package com.termuxbar.app.shizuku

import androidx.annotation.Keep
import kotlin.system.exitProcess

@Keep
class TermuxInjectorService() : ITermuxInjector.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun runInput(args: Array<String>?): Int {
        if (args == null || args.isEmpty()) return -1
        return try {
            val cmd = ArrayList<String>(args.size + 1)
            cmd.add("/system/bin/input")
            cmd.addAll(args)
            val proc = ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .start()
            proc.waitFor()
        } catch (_: Throwable) {
            -1
        }
    }
}
