package com.gameporter.factory;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Installs APKs through Android's PackageInstaller and reports the result. */
public final class Installer {

    public interface Listener {
        void onInstallResult(String label, boolean success, String message);
    }

    private static Listener listener;

    public static void setListener(Listener l) {
        listener = l;
    }

    private Installer() {}

    public static void install(Context context, File apk, String label) throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setSize(apk.length());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Lets Android 12+ update apps GamePorter installed earlier without asking again.
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int sessionId = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(sessionId)) {
            try (InputStream in = new FileInputStream(apk);
                 OutputStream out = session.openWrite("base.apk", 0, apk.length())) {
                byte[] buf = new byte[256 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                session.fsync(out);
            }
            Intent callback = new Intent(context, ResultReceiver.class).putExtra("label", label);
            PendingIntent pending = PendingIntent.getBroadcast(context, sessionId, callback,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            session.commit(pending.getIntentSender());
        } catch (IOException | RuntimeException e) {
            installer.abandonSession(sessionId);
            throw e;
        }
    }

    /** Receives PackageInstaller's status: asks the user to confirm, then reports success/failure. */
    public static final class ResultReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            String label = intent.getStringExtra("label");
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = Build.VERSION.SDK_INT >= 33
                        ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                        : legacyIntentExtra(intent);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(confirm);
                }
                return;
            }
            boolean ok = status == PackageInstaller.STATUS_SUCCESS;
            String message = ok ? "Installed" : explain(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            new Handler(Looper.getMainLooper()).post(() -> {
                if (listener != null) listener.onInstallResult(label, ok, message);
            });
        }

        @SuppressWarnings("deprecation")
        private static Intent legacyIntentExtra(Intent intent) {
            return intent.getParcelableExtra(Intent.EXTRA_INTENT);
        }

        private static String explain(int status, String detail) {
            String d = detail == null ? "" : " (" + detail + ")";
            switch (status) {
                case PackageInstaller.STATUS_FAILURE_ABORTED:
                    return "Install cancelled";
                case PackageInstaller.STATUS_FAILURE_CONFLICT:
                    return "An app with the same ID but a different signature is already installed. "
                            + "Uninstall the old one, then try again" + d;
                case PackageInstaller.STATUS_FAILURE_BLOCKED:
                    return "Android blocked the install" + d;
                case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
                    return "This phone can't run that app" + d;
                case PackageInstaller.STATUS_FAILURE_STORAGE:
                    return "Not enough storage" + d;
                case PackageInstaller.STATUS_FAILURE_INVALID:
                    return "Android says the APK is invalid" + d;
                default:
                    return "Install failed" + d;
            }
        }
    }
}
