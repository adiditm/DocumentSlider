package com.technodna.documentslider;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/** Handles runtime storage permissions and triggers automatic restore/sync of albums, settings, and annotations. */
public abstract class BaseActivity extends AppCompatActivity {
    private static final int REQ_STORAGE = 42;
    private static boolean askedWrite;
    private Runnable pendingGranted;

    protected void withStorage(Runnable onGranted) {
        if (Build.VERSION.SDK_INT < 23) {
            AppBackup.restoreOrInit(this);
            onGranted.run();
            return;
        }
        boolean hasRead = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
        boolean hasWrite = ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
        if (hasRead && (hasWrite || askedWrite)) {
            AppBackup.restoreOrInit(this);
            onGranted.run();
            return;
        }
        pendingGranted = onGranted;
        askedWrite = true;
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE},
                REQ_STORAGE);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code != REQ_STORAGE) return;
        Runnable r = pendingGranted;
        pendingGranted = null;
        boolean hasRead = Build.VERSION.SDK_INT < 23
                || ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
        if (hasRead) {
            AppBackup.restoreOrInit(this);
            if (r != null) r.run();
        } else {
            Toast.makeText(this, Lang.t(this,
                    "Storage permission is required to read images & PDFs",
                    "Izin penyimpanan diperlukan untuk membaca gambar & PDF"), Toast.LENGTH_LONG).show();
        }
    }

    protected int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
