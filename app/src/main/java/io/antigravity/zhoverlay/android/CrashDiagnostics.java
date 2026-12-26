package io.antigravity.zhoverlay.android;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 零依赖本地崩溃诊断与报告工具：
 * 仅使用 Android 基础系统信息与标准 Java I/O，确保在 UI/资源异常时仍可稳定落盘完整堆栈。
 */
public final class CrashDiagnostics {
    private static final String FILE_LAST_CRASH = "last_crash_report.txt";
    private static final String FILE_LAST_CRASH_TMP = "last_crash_report.txt.tmp";

    private static boolean handlerInstalled = false;
    private static Thread.UncaughtExceptionHandler previousHandler;

    private CrashDiagnostics() {
    }

    /**
     * 幂等安装全局未捕获异常处理器，异常时先同步写入私有文件再转交系统默认处理。
     */
    public static synchronized void installGlobalHandler(Context context) {
        if (handlerInstalled || context == null) {
            return;
        }
        final Context appCtx = safeAppContext(context);
        previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                String threadName = (thread == null || thread.getName() == null)
                        ? "unknown"
                        : thread.getName();
                recordCrash(appCtx, "Uncaught:" + threadName, throwable);
            } catch (Throwable ignored) {
                // 异常落盘失败绝不阻断或覆盖原有未捕获异常。
            }
            if (previousHandler != null) {
                previousHandler.uncaughtException(thread, throwable);
            }
        });
        handlerInstalled = true;
    }

    /**
     * 组装设备、版本与完整堆栈信息并尝试落盘；无论写入是否成功均返回内存中的完整报告文本。
     */
    public static String recordCrash(Context context, String stage, Throwable throwable) {
        String report = buildReport(context, stage, throwable);
        if (context == null) {
            return report;
        }
        try {
            File target = getCrashFile(context);
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            byte[] bytes = report.getBytes(StandardCharsets.UTF_8);
            File tmp = new File(parent, FILE_LAST_CRASH_TMP);
            boolean wroteViaTmp = false;
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(bytes);
                fos.flush();
                fos.getFD().sync();
                wroteViaTmp = true;
            } catch (Throwable ignored) {
                wroteViaTmp = false;
            }
            if (wroteViaTmp && tmp.renameTo(target)) {
                return report;
            }
            try (FileOutputStream fos = new FileOutputStream(target, false)) {
                fos.write(bytes);
                fos.flush();
            } catch (Throwable ignored) {
                // 只读或磁盘异常时忽略，调用方仍可使用返回的报告字符串直接展示。
            }
            if (tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (Throwable ignored) {
            // 诊断工具绝不能抛出二次异常。
        }
        return report;
    }

    /**
     * 读取上次保存的崩溃报告；不存在或为空时返回 null。
     */
    public static String readLastCrash(Context context) {
        if (context == null) {
            return null;
        }
        try {
            File file = getCrashFile(context);
            if (!file.exists() || file.length() <= 0L) {
                return null;
            }
            try (FileInputStream fis = new FileInputStream(file)) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int len;
                while ((len = fis.read(buffer)) != -1) {
                    bos.write(buffer, 0, len);
                }
                String text = bos.toString(StandardCharsets.UTF_8.name()).trim();
                return text.isEmpty() ? null : text;
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * 安全清理已保存的崩溃报告及临时文件。
     */
    public static void clearLastCrash(Context context) {
        if (context == null) {
            return;
        }
        try {
            File target = getCrashFile(context);
            if (target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            File tmp = new File(target.getParentFile(), FILE_LAST_CRASH_TMP);
            if (tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (Throwable ignored) {
            // 忽略删除异常。
        }
    }

    private static Context safeAppContext(Context context) {
        try {
            Context app = context.getApplicationContext();
            return app != null ? app : context;
        } catch (Throwable ignored) {
            return context;
        }
    }

    private static File getCrashFile(Context context) {
        return new File(safeAppContext(context).getFilesDir(), FILE_LAST_CRASH);
    }

    private static String buildReport(Context context, String stage, Throwable throwable) {
        StringBuilder sb = new StringBuilder();
        try {
            String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US)
                    .format(new Date());
            sb.append("时间: ").append(time).append('\n');
        } catch (Throwable ignored) {
            sb.append("时间: unknown\n");
        }

        sb.append("应用: ").append(readVersionSummary(context)).append('\n');

        try {
            sb.append("设备: ")
                    .append(safeStr(Build.MANUFACTURER)).append(' ')
                    .append(safeStr(Build.MODEL)).append('\n');
            sb.append("系统: Android ").append(safeStr(Build.VERSION.RELEASE))
                    .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
            sb.append("构建: ").append(safeStr(Build.DISPLAY)).append('\n');
        } catch (Throwable ignored) {
            sb.append("设备: unknown\n");
        }

        sb.append("阶段: ").append(stage == null ? "unknown" : stage).append("\n\n");

        if (throwable != null) {
            try {
                StringWriter sw = new StringWriter();
                PrintWriter pw = new PrintWriter(sw);
                throwable.printStackTrace(pw);
                pw.flush();
                sb.append(sw.toString());
            } catch (Throwable ignored) {
                sb.append(throwable.getClass().getName())
                        .append(": ")
                        .append(throwable.getMessage());
            }
        } else {
            sb.append("(无 Throwable 对象)");
        }
        return sb.toString();
    }

    private static String readVersionSummary(Context context) {
        if (context == null) {
            return "unknown";
        }
        try {
            Context appCtx = safeAppContext(context);
            PackageInfo info = appCtx.getPackageManager()
                    .getPackageInfo(appCtx.getPackageName(), 0);
            String versionName = info.versionName == null ? "unknown" : info.versionName;
            long versionCode = info.getLongVersionCode();
            return appCtx.getPackageName() + " " + versionName + " (" + versionCode + ")";
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    private static String safeStr(String value) {
        return value == null ? "unknown" : value;
    }
}
