package fr.noteit.local;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

final class Ui {
    private Ui() {}

    static int dp(Context context, float value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }

    private static boolean dark(Context context) {
        int mode = context.getResources().getConfiguration().uiMode;
        return (mode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    static int bg(Context context) { return dark(context) ? 0xFF171614 : 0xFFF8F7F4; }
    static int surface(Context context) { return dark(context) ? 0xFF252321 : Color.WHITE; }
    static int ink(Context context) { return dark(context) ? 0xFFF4F0EA : 0xFF25221F; }
    static int muted(Context context) { return dark(context) ? 0xFFBDB6AD : 0xFF6D665E; }
    static int accent(Context context) { return dark(context) ? 0xFFFFA98C : 0xFFB64224; }
    static int line(Context context) { return dark(context) ? 0xFF45413B : 0xFFE0DBD4; }

    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(color);
        result.setCornerRadius(radiusPx);
        return result;
    }

    static void bars(Activity activity) {
        Window window = activity.getWindow();
        View content = activity.findViewById(android.R.id.content);
        content.setBackgroundColor(bg(activity));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            window.setNavigationBarContrastEnforced(false);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(dark(activity) ? 0 : lightBars, lightBars);
            }
            content.setOnApplyWindowInsetsListener((view, insets) -> {
                int types = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                        | WindowInsets.Type.ime();
                Insets edges = insets.getInsets(types);
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
                return WindowInsets.CONSUMED;
            });
            content.requestApplyInsets();
        }
    }
}
