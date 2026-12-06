package net.ryuya_dev.galaxymemorydiet;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Root シェル（su）を安全かつタイムアウト付きで実行するユーティリティ。
 */
public final class RootShell {

    /** 既定のコマンド実行タイムアウト（ミリ秒）。 */
    public static final long DEFAULT_TIMEOUT_MS = 15_000L;

    /** ZRAM 再構築を伴う適用処理向けのタイムアウト（ミリ秒）。 */
    public static final long APPLY_TIMEOUT_MS = 45_000L;

    private RootShell() {
    }

    /**
     * コマンド実行結果を表す不変オブジェクト。
     */
    public static final class Result {
        public final int exitCode;
        public final String stdout;
        public final String stderr;
        public final boolean timedOut;

        public Result(int exitCode, String stdout, String stderr, boolean timedOut) {
            this.exitCode = exitCode;
            this.stdout = stdout != null ? stdout : "";
            this.stderr = stderr != null ? stderr : "";
            this.timedOut = timedOut;
        }

        /** 正常終了したかどうかを返す。 */
        public boolean isSuccess() {
            return !timedOut && exitCode == 0;
        }

        /** エラー表示用の簡潔なメッセージを返す。 */
        public String errorSummary() {
            if (timedOut) {
                return "timeout";
            }
            String err = stderr.trim();
            if (!err.isEmpty()) {
                return err;
            }
            String out = stdout.trim();
            if (!out.isEmpty()) {
                return out;
            }
            return "exit=" + exitCode;
        }
    }

    /**
     * Root 権限が付与されているかを確認する。
     */
    public static boolean hasRoot() {
        Result result = run("id -u", 5_000L);
        return result.isSuccess() && "0".equals(result.stdout.trim());
    }

    /**
     * 既定タイムアウトで su コマンドを実行する。
     */
    public static Result run(String command) {
        return run(command, DEFAULT_TIMEOUT_MS);
    }

    /**
     * 指定タイムアウトで su コマンドを実行する。
     * 標準出力と標準エラーは別スレッドで読み切り、バッファ詰まりによるデッドロックを防ぐ。
     */
    public static Result run(String command, long timeoutMs) {
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder("su", "-c", command);
            process = builder.start();

            ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
            ByteArrayOutputStream errBuf = new ByteArrayOutputStream();

            final Process procRef = process;
            Thread outThread = new Thread(() -> drainStream(procRef.getInputStream(), outBuf), "RootShell-stdout");
            Thread errThread = new Thread(() -> drainStream(procRef.getErrorStream(), errBuf), "RootShell-stderr");
            outThread.start();
            errThread.start();

            boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                outThread.join(1_000L);
                errThread.join(1_000L);
                return new Result(
                        -1,
                        outBuf.toString(StandardCharsets.UTF_8.name()),
                        errBuf.toString(StandardCharsets.UTF_8.name()),
                        true
                );
            }

            outThread.join(2_000L);
            errThread.join(2_000L);
            return new Result(
                    process.exitValue(),
                    outBuf.toString(StandardCharsets.UTF_8.name()),
                    errBuf.toString(StandardCharsets.UTF_8.name()),
                    false
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            return new Result(-1, "", "interrupted", false);
        } catch (IOException e) {
            return new Result(-1, "", e.getMessage() != null ? e.getMessage() : "io error", false);
        }
    }

    private static void drainStream(InputStream in, ByteArrayOutputStream out) {
        byte[] buffer = new byte[4096];
        try (InputStream stream = in) {
            int n;
            while ((n = stream.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
        } catch (IOException ignored) {
            // プロセス強制終了時のクローズ例外は無視する
        }
    }
}
