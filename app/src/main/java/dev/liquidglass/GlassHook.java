package dev.liquidglass;

import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.DisplayMetrics;
import android.view.View;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class GlassHook implements IXposedHookLoadPackage {

    private static final int APPLIED_TAG = 0x7f0b1337;
    private static final int BLUR_RADIUS_PX = 55;
    private static final float CORNER_DP = 24f;
    private static final Set<String> LOGGED = Collections.synchronizedSet(new HashSet<>());

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.android.systemui".equals(lpparam.packageName)) return;
        XposedBridge.log("LG: loaded in SystemUI");

        XposedHelpers.findAndHookMethod(
                View.class,
                "onSizeChanged",
                int.class, int.class, int.class, int.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        View v = (View) param.thisObject;
                        int w = (int) param.args[0];
                        int h = (int) param.args[1];
                        if (w <= 0 || h <= 0) return;

                        String cls = v.getClass().getName();
                        String lower = cls.toLowerCase();
                        if (!lower.contains("transsion")) return;
                        if (!lower.contains("controlcenter") && !lower.contains("qs") && !lower.contains("tile")) {
                            return;
                        }

                        DisplayMetrics dm = v.getResources().getDisplayMetrics();
                        float d = dm.density;
                        int wDp = Math.round(w / d);
                        int hDp = Math.round(h / d);

                        if (LOGGED.add(cls)) {
                            XposedBridge.log("LG: match " + cls + " " + wDp + "x" + hDp + "dp");
                        }

                        if (wDp < 44 || hDp < 44 || hDp > 280) return;
                        if (Boolean.TRUE.equals(v.getTag(APPLIED_TAG))) return;

                        applyGlass(v, d, cls);
                    }
                }
        );
    }

    private static void applyGlass(View v, float density, String cls) {
        try {
            float cornerPx = CORNER_DP * density;

            GradientDrawable rim = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.argb(65, 255, 255, 255), Color.argb(18, 255, 255, 255)}
            );
            rim.setCornerRadius(cornerPx);
            rim.setStroke(Math.max(1, Math.round(1.5f * density)), Color.argb(175, 255, 255, 255));

            Drawable bg = rim;
            try {
                Object viewRoot = XposedHelpers.callMethod(v, "getViewRootImpl");
                if (viewRoot != null) {
                    Drawable blur = (Drawable) XposedHelpers.callMethod(viewRoot, "createBackgroundBlurDrawable");
                    if (blur != null) {
                        XposedHelpers.callMethod(blur, "setBlurRadius", BLUR_RADIUS_PX);
                        XposedHelpers.callMethod(blur, "setCornerRadius", cornerPx);
                        XposedHelpers.callMethod(blur, "setColor", Color.argb(45, 255, 255, 255));
                        bg = new LayerDrawable(new Drawable[]{blur, rim});
                    }
                }
            } catch (Throwable blurErr) {
                if (LOGGED.add("blurErr")) {
                    XposedBridge.log("LG: blur fallback: " + blurErr.getMessage());
                }
            }

            v.setBackground(bg);
            v.setClipToOutline(true);
            v.setTag(APPLIED_TAG, Boolean.TRUE);
            if (LOGGED.add("ok:" + cls)) {
                XposedBridge.log("LG: applied " + cls);
            }
        } catch (Throwable t) {
            XposedBridge.log("LG: err " + t.getMessage());
        }
    }
}
