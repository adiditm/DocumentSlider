package com.technodna.documentslider;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/** Handles the runtime storage permission (Android 6+; on 5.x it is granted at install). */
public abstract class BaseActivity extends AppCompatActivity {
    private static final int REQ_STORAGE = 42;
    private Runnable pendingGranted;

    protected void withStorage(Runnable onGranted) {
        if (Build.VERSION.SDK_INT < 23
                || ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED) {
            onGranted.run();
            return;
        }
        pendingGranted = onGranted;
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_STORAGE);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code != REQ_STORAGE) return;
        Runnable r = pendingGranted;
        pendingGranted = null;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            if (r != null) r.run();
        } else {
            Toast.makeText(this, "Izin penyimpanan diperlukan untuk membaca gambar & PDF", Toast.LENGTH_LONG).show();
        }
    }

    protected int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
