package com.nhandev.notificationfix.domain

import android.content.pm.PackageManager
import android.util.Log
import com.nhandev.notificationfix.domain.model.PrivilegeMode
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.util.concurrent.TimeUnit

/** Unified result from a privileged shell command. */
data class ShellResult(
    val success: Boolean,
    val output: String,
    val error: String = "",
)

/**
 * Executes shell commands via Shizuku (ADB privilege, no Root required).
 * Includes strict process timeout protection so hung dumpsys calls never drain battery.
 */
class ShizukuHelper {

    companion object {
        private const val DEFAULT_TIMEOUT_SEC = 10L
    }

    val isAvailable: Boolean
        get() = try {
            Shizuku.pingBinder()
        } catch (_: Exception) {
            false
        }

    val hasPermission: Boolean
        get() = try {
            isAvailable && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }

    fun requestPermission(requestCode: Int = 1001) {
        if (isAvailable) {
            try {
                Shizuku.requestPermission(requestCode)
            } catch (_: Exception) {
            }
        }
    }

    fun runCommand(command: String, timeoutSec: Long = DEFAULT_TIMEOUT_SEC): ShellResult {
        if (!hasPermission) return ShellResult(false, "", "Chưa cấp quyền Shizuku")
        var process: ShizukuRemoteProcess? = null
        return try {
            val newProcessMethod = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            )
            newProcessMethod.isAccessible = true
            process = newProcessMethod.invoke(
                null,
                arrayOf("sh", "-c", command),
                null,
                "/",
            ) as ShizukuRemoteProcess

            val stdoutBuilder = StringBuilder()
            val stderrBuilder = StringBuilder()
            val outThread = Thread {
                try {
                    process.inputStream.bufferedReader().use { stdoutBuilder.append(it.readText()) }
                } catch (_: Exception) {
                }
            }
            val errThread = Thread {
                try {
                    process.errorStream.bufferedReader().use { stderrBuilder.append(it.readText()) }
                } catch (_: Exception) {
                }
            }
            outThread.start()
            errThread.start()

            // IMPORTANT: ShizukuRemoteProcess does NOT override Process.waitFor(timeout, unit);
            // calling Process.waitFor(timeout, unit) hits exitValue() over Binder IPC which throws immediately!
            // Always use Shizuku's native waitForTimeout(timeout, unit).
            val finished = process.waitForTimeout(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                process.destroy()
                Log.w("ShizukuShell", "Command timed out after ${timeoutSec}s")
                return ShellResult(false, stdoutBuilder.toString().trim(), "Timeout after ${timeoutSec}s")
            }
            outThread.join(2000)
            errThread.join(2000)

            val exitCode = try {
                process.exitValue()
            } catch (_: Exception) {
                0
            }
            ShellResult(
                success = exitCode == 0,
                output = stdoutBuilder.toString().trim(),
                error = stderrBuilder.toString().trim(),
            )
        } catch (e: Exception) {
            val causeMsg = e.cause?.message ?: e.message ?: "Shizuku shell error"
            Log.e("ShizukuShell", "runCommand failed: $causeMsg", e)
            ShellResult(false, "", causeMsg)
        } finally {
            try {
                process?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    /** Spawns a long-running streaming process (e.g. `getevent -ql /dev/input/event0`) without a subshell wrapper. */
    fun startProcess(cmd: Array<String>): Process? {
        if (!hasPermission) return null
        return try {
            val newProcessMethod = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            )
            newProcessMethod.isAccessible = true
            newProcessMethod.invoke(null, cmd, null, "/") as ShizukuRemoteProcess
        } catch (e: Exception) {
            Log.w("ShizukuShell", "startProcess failed: ${(e.cause ?: e).message}")
            null
        }
    }
}

/**
 * Executes shell commands via Root (Magisk / KernelSU / APatch) using libsu.
 */
class RootHelper {

    val isAvailable: Boolean
        get() = try {
            com.topjohnwu.superuser.Shell.isAppGrantedRoot() == true
        } catch (_: Exception) {
            false
        }

    fun runCommand(command: String): ShellResult {
        if (!isAvailable) return ShellResult(false, "", "Chưa có quyền Root")
        return try {
            val result = com.topjohnwu.superuser.Shell.cmd(command).exec()
            ShellResult(
                success = result.isSuccess,
                output = result.out.joinToString("\n").trim(),
                error = result.err.joinToString("\n").trim(),
            )
        } catch (e: Exception) {
            ShellResult(false, "", e.message ?: "Root shell error")
        }
    }

    fun startProcess(cmd: Array<String>): Process? {
        if (!isAvailable) return null
        return try {
            val escaped = cmd.joinToString(" ") { arg ->
                "'" + arg.replace("'", "'\\''") + "'"
            }
            ProcessBuilder("su", "-c", "exec $escaped").start()
        } catch (e: Exception) {
            Log.w("RootShell", "startProcess failed: ${e.message}")
            null
        }
    }
}

/**
 * Unified shell runner prioritizing Shizuku, falling back seamlessly to Root.
 * Supports single-fork batched execution to reduce CPU wakeups by >10x.
 */
class ShellExecutor(
    val shizuku: ShizukuHelper,
    val root: RootHelper,
) {
    val hasPrivilege: Boolean
        get() = shizuku.hasPermission || root.isAvailable

    fun detectMode(): PrivilegeMode = when {
        shizuku.hasPermission -> PrivilegeMode.SHIZUKU
        root.isAvailable -> PrivilegeMode.ROOT
        else -> PrivilegeMode.NONE
    }

    fun run(command: String, timeoutSec: Long = 10L): ShellResult = when {
        shizuku.hasPermission -> shizuku.runCommand(command, timeoutSec)
        root.isAvailable -> root.runCommand(command)
        else -> ShellResult(false, "", "Cần cấp quyền Shizuku hoặc Root")
    }

    /** Executes multiple shell lines inside ONE process fork for maximum speed & battery life. */
    fun runBatch(commands: List<String>, timeoutSec: Long = 15L): ShellResult {
        if (commands.isEmpty()) return ShellResult(true, "")
        return run(commands.joinToString("\n"), timeoutSec)
    }

    fun startProcess(cmd: Array<String>): Process? = when {
        shizuku.hasPermission -> shizuku.startProcess(cmd)
        root.isAvailable -> root.startProcess(cmd)
        else -> null
    }
}
