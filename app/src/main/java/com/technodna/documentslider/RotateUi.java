package com.technodna.documentslider;

import android.app.Activity;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Shared Rotate & Done dialog with live preview.
 * Nothing is written to disk until the user confirms with Done; Cancel leaves files untouched.
 */
public final class RotateUi {
    private RotateUi() {
    }

    public static void show(final Activity a, List<MediaItem> rawTargets, final int pageOrAll, final Runnable onSaved) {
        final List<MediaItem> targets = new ArrayList<>();
        if (rawTargets != null) {
            for (MediaItem m : rawTargets) {
                if (MediaRotator.canRotate(m)) targets.add(m);
            }
        }
        if (targets.isEmpty()) {
            Toast.makeText(a,
                    Lang.t(a, "Word documents cannot be rotated", "Dokumen Word tidak bisa diputar"),
                    Toast.LENGTH_SHORT).show();
            return;
        }

        final MediaItem previewItem = targets.get(0);
        final int previewPage = pageOrAll >= 0 ? pageOrAll : 0;
        final float d = a.getResources().getDisplayMetrics().density;
        final int[] angle = {0};
        final Bitmap[] baseBmp = {null};
        final Bitmap[] shownBmp = {null};
        final boolean[] saving = {false};

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0F172A);
        root.setPadding(Math.round(14 * d), Math.round(12 * d), Math.round(14 * d), Math.round(12 * d));

        TextView subtitle = new TextView(a);
        subtitle.setTextColor(0xFFCBD5E1);
        subtitle.setTextSize(12.5f);
        String msg = targets.size() > 1
                ? Lang.t(a,
                "Preview of \"" + previewItem.name + "\" — rotation applies to " + targets.size() + " files permanently.",
                "Pratinjau \"" + previewItem.name + "\" — putaran diterapkan permanen ke " + targets.size() + " file.")
                : (previewItem.pdf && pageOrAll >= 0
                ? Lang.t(a, "Page " + (pageOrAll + 1) + " — saved permanently to disk on Done.",
                "Halaman " + (pageOrAll + 1) + " — disimpan permanen ke file saat Selesai.")
                : Lang.t(a, "Saved permanently to disk on Done.", "Disimpan permanen ke file saat Selesai."));
        subtitle.setText(msg);
        subtitle.setPadding(0, 0, 0, Math.round(8 * d));
        root.addView(subtitle);

        FrameLayout stage = new FrameLayout(a);
        stage.setBackgroundColor(0xFF020617);
        int stageH = Math.min(Math.round(340 * d), Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.45f));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, stageH);
        slp.bottomMargin = Math.round(10 * d);
        root.addView(stage, slp);

        final ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        stage.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final TextView badge = new TextView(a);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(12);
        badge.setText("0°");
        badge.setPadding(Math.round(8 * d), Math.round(3 * d), Math.round(8 * d), Math.round(3 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xB31E293B);
        bg.setCornerRadius(8 * d);
        UiStyle.setBg(badge, bg);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        blp.setMargins(0, Math.round(8 * d), Math.round(8 * d), 0);
        stage.addView(badge, blp);

        final ProgressBar pb = new ProgressBar(a);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(Math.round(40 * d), Math.round(40 * d), Gravity.CENTER);
        stage.addView(pb, plp);

        LinearLayout actions = new LinearLayout(a);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        final Button rotBtn = UiStyle.styledBtn(a, Lang.t(a, "Rotate 90°", "Putar 90°"),
                R.drawable.ic_rotate, UiStyle.BLUE, Color.WHITE, 0);
        rotBtn.setEnabled(false);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rlp.rightMargin = Math.round(8 * d);
        actions.addView(rotBtn, rlp);

        final Button cancelBtn = UiStyle.styledBtn(a, Lang.t(a, "Cancel", "Batal"),
                0, 0xFF334155, Color.WHITE, 0);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = Math.round(8 * d);
        actions.addView(cancelBtn, clp);

        final Button doneBtn = UiStyle.styledBtn(a, Lang.t(a, "Done", "Selesai"),
                R.drawable.ic_check, UiStyle.EMERALD, Color.WHITE, 0);
        doneBtn.setEnabled(false);
        actions.addView(doneBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(actions);

        String title = targets.size() > 1
                ? Lang.t(a, "Rotate " + targets.size() + " files", "Putar " + targets.size() + " file")
                : previewItem.name;
        final AlertDialog dlg = new AlertDialog.Builder(a)
                .setTitle(title)
                .setView(root)
                .create();

        final Runnable updatePreview = new Runnable() {
            @Override
            public void run() {
                badge.setText(angle[0] + "°");
                doneBtn.setEnabled(!saving[0] && angle[0] != 0 && baseBmp[0] != null);
                if (baseBmp[0] == null || baseBmp[0].isRecycled()) return;
                if (angle[0] == 0) {
                    if (shownBmp[0] != null && shownBmp[0] != baseBmp[0] && !shownBmp[0].isRecycled()) {
                        shownBmp[0].recycle();
                    }
                    shownBmp[0] = baseBmp[0];
                    iv.setImageBitmap(baseBmp[0]);
                    return;
                }
                Matrix m = new Matrix();
                m.postRotate(angle[0]);
                Bitmap r = Bitmap.createBitmap(baseBmp[0], 0, 0, baseBmp[0].getWidth(), baseBmp[0].getHeight(), m, true);
                if (shownBmp[0] != null && shownBmp[0] != baseBmp[0] && !shownBmp[0].isRecycled()) {
                    shownBmp[0].recycle();
                }
                shownBmp[0] = r;
                iv.setImageBitmap(r);
            }
        };

        rotBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (saving[0] || baseBmp[0] == null) return;
                angle[0] = (angle[0] + 90) % 360;
                updatePreview.run();
            }
        });

        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!saving[0]) dlg.dismiss();
            }
        });

        doneBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (saving[0] || angle[0] == 0) return;
                saving[0] = true;
                pb.setVisibility(View.VISIBLE);
                rotBtn.setEnabled(false);
                cancelBtn.setEnabled(false);
                doneBtn.setEnabled(false);
                dlg.setCancelable(false);
                final int deg = angle[0];

                Bg.call(new Callable<String>() {
                    @Override
                    public String call() {
                        int ok = 0;
                        String lastErr = null;
                        for (MediaItem it : targets) {
                            try {
                                MediaRotator.rotate(a.getApplicationContext(), it,
                                        targets.size() == 1 ? pageOrAll : -1, deg);
                                ok++;
                            } catch (Exception e) {
                                lastErr = e.getMessage();
                            }
                        }
                        if (ok == 0) return lastErr != null ? lastErr : "Failed";
                        return "";
                    }
                }, new Bg.Callback<String>() {
                    @Override
                    public void done(String err) {
                        saving[0] = false;
                        if (a.isFinishing()) return;
                        if (err != null && !err.isEmpty()) {
                            pb.setVisibility(View.GONE);
                            rotBtn.setEnabled(true);
                            cancelBtn.setEnabled(true);
                            doneBtn.setEnabled(true);
                            dlg.setCancelable(true);
                            Toast.makeText(a, Lang.t(a, "Rotate failed: ", "Gagal memutar: ") + err, Toast.LENGTH_LONG).show();
                            return;
                        }
                        dlg.dismiss();
                        Toast.makeText(a,
                                Lang.t(a, "Saved permanently (" + deg + "°)", "Disimpan permanen (" + deg + "°)"),
                                Toast.LENGTH_SHORT).show();
                        if (onSaved != null) onSaved.run();
                    }
                });
            }
        });

        dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                iv.setImageDrawable(null);
                if (shownBmp[0] != null && shownBmp[0] != baseBmp[0] && !shownBmp[0].isRecycled()) {
                    shownBmp[0].recycle();
                }
                if (baseBmp[0] != null && !baseBmp[0].isRecycled()) {
                    baseBmp[0].recycle();
                }
                shownBmp[0] = null;
                baseBmp[0] = null;
            }
        });

        dlg.show();

        Bg.call(new Callable<Bitmap>() {
            @Override
            public Bitmap call() {
                if (previewItem.pdf) {
                    return PdfDoc.renderCached(a.getApplicationContext(), previewItem.uriObj(), previewPage, 900);
                }
                return ThumbLoader.decode(a.getApplicationContext(), previewItem.uriObj(), 900, false);
            }
        }, new Bg.Callback<Bitmap>() {
            @Override
            public void done(Bitmap b) {
                if (!dlg.isShowing() || a.isFinishing()) {
                    if (b != null && !b.isRecycled()) b.recycle();
                    return;
                }
                pb.setVisibility(View.GONE);
                if (b == null) {
                    Toast.makeText(a, Lang.t(a, "Cannot preview file", "Tidak bisa membuka pratinjau"), Toast.LENGTH_SHORT).show();
                    dlg.dismiss();
                    return;
                }
                baseBmp[0] = b;
                rotBtn.setEnabled(true);
                updatePreview.run();
            }
        });
    }
}
