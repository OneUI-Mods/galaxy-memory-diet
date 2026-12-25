package net.ryuya_dev.galaxymemorydiet

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Root シェル（su）を安全かつタイムアウト付きで実行するユーティリティ。
 */
object RootShell {

    /** 既定のコマンド実行タイムアウト（ミリ秒）。 */
    const val DEFAULT_TIMEOUT_MS: Long = 15_000L

    /** ZRAM 再構築を伴う適用処理向けのタイムアウト（ミリ秒）。 */
    const val APPLY_TIMEOUT_MS: Long = 90_000L

    /**
     * コマンド実行結果を表す不変モデル。
     */
    data class Result(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
        val timedOut: Boolean,
    ) {
        /** 正常終了したかどうかを返す。 */
        val isSuccess: Boolean
            get() = !timedOut && exitCode == 0

        /** 明示的な権限拒否だけを、通信障害やシェル内の異常終了と区別する。 */
        val rootDenied: Boolean
            get() = !timedOut && (exitCode == ROOT_DENIED ||
                (exitCode == 1 && stderr.trim().lowercase() in DENIAL_MESSAGES))

        /** エラー表示用の簡潔なメッセージを返す。 */
        fun errorSummary(): String =
            when {
                timedOut -> "timeout"
                stderr.isNotBlank() -> stderr.trim()
                stdout.isNotBlank() -> stdout.trim()
                else -> "exit=$exitCode"
            }
    }

    const val ROOT_DENIED = 77
    private val DENIAL_MESSAGES = setOf(
        "permission denied", "su: permission denied", "su: access denied", "access denied",
    )

    /**
     * 指定タイムアウトで su コマンドを実行する。
     * 標準出力と標準エラーは別スレッドで読み切り、バッファ詰まりによるデッドロックを防ぐ。
     */
    fun run(command: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Result =
        execute(listOf("su", "-c", command), timeoutMs)

    internal fun execute(arguments: List<String>, timeoutMs: Long): Result {
        var process: Process? = null
        return try {
            process = ProcessBuilder(arguments).start()
            process.outputStream.close()
            val outBuf = ByteArrayOutputStream()
            val errBuf = ByteArrayOutputStream()
            val readers = listOf(
                Thread({ drainStream(process.inputStream, outBuf) }, "RootShell-stdout"),
                Thread({ drainStream(process.errorStream, errBuf) }, "RootShell-stderr"),
            )
            readers.forEach { it.start() }

            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) process.destroyForcibly()
            readers.forEach { it.join(1_000L) }
            // 子プロセスが出力を開いたままなら、途中までの応答を成功扱いしない。
            val timedOut = !finished || readers.any { it.isAlive }
            if (timedOut) {
                closeStream(process.inputStream)
                closeStream(process.errorStream)
            }
            Result(
                exitCode = if (timedOut) -1 else process.exitValue(),
                stdout = outBuf.toString(StandardCharsets.UTF_8),
                stderr = errBuf.toString(StandardCharsets.UTF_8),
                timedOut = timedOut,
            )
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            process?.destroyForcibly()
            Result(exitCode = -1, stdout = "", stderr = "interrupted", timedOut = false)
        } catch (error: IOException) {
            process?.destroyForcibly()
            val missingSu = arguments.first() == "su" && error.message?.contains("error=2,") == true
            Result(if (missingSu) ROOT_DENIED else -1, "", error.message ?: "io error", false)
        }
    }

    private fun closeStream(stream: InputStream) {
        try {
            stream.close()
        } catch (_: IOException) {
            // タイムアウト後に読み取り側が既に閉じている場合は何もしない。
        }
    }

    private fun drainStream(input: InputStream, out: ByteArrayOutputStream) {
        val buffer = ByteArray(4096)
        try {
            input.use { stream ->
                while (true) {
                    val count = stream.read(buffer)
                    if (count == -1) break
                    out.write(buffer, 0, count)
                }
            }
        } catch (_: IOException) {
            // プロセス強制終了時のクローズ例外は無視する
        }
    }
}
