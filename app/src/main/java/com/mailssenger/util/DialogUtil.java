package com.mailssenger.util;

import android.app.Activity;
import android.app.Dialog;
import android.util.DisplayMetrics;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import com.mailssenger.R;

/** Small modal progress dialog used while signing in, syncing or sending. */
public final class DialogUtil {

    private DialogUtil() {
    }

    public static Dialog getLoadingDialog(Activity activity, String message) {
        final Dialog dialog = new Dialog(activity, R.style.Dialog);
        dialog.setContentView(R.layout.firset_dialog_view);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        Window window = dialog.getWindow();
        if (window != null) {
            WindowManager.LayoutParams params = window.getAttributes();
            DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
            params.width = (int) (metrics.widthPixels * 0.68f);
            window.setAttributes(params);
        }
        TextView text = dialog.findViewById(R.id.tvLoad);
        if (text != null) {
            text.setText(message);
        }
        return dialog;
    }

    /** Dismisses without throwing, safe to call from failure paths and onDestroy. */
    public static void dismissQuietly(Dialog dialog) {
        if (dialog == null) {
            return;
        }
        try {
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Exception ignored) {
            // Activity already finished.
        }
    }
}
