package com.sudosys.sudoos.linux

import java.util.concurrent.TimeUnit

/** Creates the SudoOS user account (a normal Linux user with sudo) inside Ubuntu. */
object UserAccount {
    /** Problem with [name], or null if it can be used. */
    fun nameProblem(name: String): String? = when {
        name.isEmpty() -> "Choose a user name."
        !USER_NAME.matches(name) ->
            "Use lowercase letters, digits, - and _ (start with a letter, at most 32 characters)."
        name in RESERVED_USER_NAMES -> "\"$name\" is used by Ubuntu. Choose another name."
        else -> null
    }

    /** Problem with [password], or null if it can be used. */
    fun passwordProblem(password: String, confirm: String): String? = when {
        password.length < 4 -> "Use at least 4 characters."
        password.any { it == '\n' || it == '\r' } -> "The password can't contain line breaks."
        password != confirm -> "The passwords don't match."
        else -> null
    }

    /**
     * Runs sudoos-create-user as root (installs sudo if needed, so it may download a little).
     * The password only travels through stdin; nothing is kept by the app.
     * @return null on success, otherwise the error output.
     */
    fun create(env: LinuxEnv, name: String, password: String): String? {
        val argv = env.prootCommand(listOf("/bin/bash", "/usr/local/bin/sudoos-create-user", name))
        val pb = ProcessBuilder(argv).directory(env.rootfs.parentFile).redirectErrorStream(true)
        pb.environment().apply {
            clear()
            env.hostEnv().forEach { kv -> kv.split("=", limit = 2).let { put(it[0], it[1]) } }
        }
        val process = pb.start()
        process.outputStream.bufferedWriter().use { it.write(password); it.write("\n") }
        val output = StringBuilder()
        val reader = Thread { output.append(process.inputStream.bufferedReader().readText()) }.apply { start() }
        if (!process.waitFor(10, TimeUnit.MINUTES)) {
            process.destroyForcibly()
            return "Timed out. Check your internet connection and try again."
        }
        reader.join(2000)
        return if (process.exitValue() == 0 && env.userName == name) null
        else output.toString().lines().filter { it.isNotBlank() }.takeLast(6).joinToString("\n")
            .ifEmpty { "Could not create the account." }
    }
}
