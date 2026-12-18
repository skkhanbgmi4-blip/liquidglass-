package dev.liquidglass;

import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Applies a liquid-glass look to the HiOS 17 control center panel inside System UI.
 * Only large views (the panel itself) are changed; small icons are skipped.
 * Matches are logged with prefix "LG:" so they can be checked in LSPosed logs.
 */
public class GlassHook implements IXposedHookLoadPackage {

    private static final String TAG = "LG: ";
    private static final int APPLIED_TAG = 0x7f0c4c47; // resource-style key (must be >= 0x02000000)

    // Tuning
    private static final float REFRACTION = 0.18f;   // lens strength at the edges
    private static final float BLUR_RADIUS = 22f;    // px, content blur
    private static final int RIM_ALPHA_TOP = 210;    // 0-255
    private static final int RIM_ALPHA_BOTTOM = 70;
    private static final float RIM_WIDTH_DP = 2.5f;
    private static final float CORNER_DP = 36f;

    // Size filter: only views at least this wide (percent of screen) and this tall (dp)
    private static final int MIN_WIDTH_PERCENT = 70;
    private static final int MIN_HEIGHT_DP = 300;

    private static final String AGSL =
            "uniform shader content;\n"
          + "uniform float2 size;\n"
          + "uniform float strength;\n"
          + "half4 main(float2 coord) {\n"
          + "    float2 c = (coord / size) - 0.5;\n"
          + "    float edge = pow(max(abs(c.x), abs(c.y)) * 2.0, 4.0);\n"
          + "    float2 off = c * size * strength * edge;\n"
          + "    half4 r = content.eval(coord - off * 1.06);\n"
          + "    half4 g = content.eval(coord - off);\n"
          + "    half4 b = content.eval(coord - off * 0.94);\n"
          + "    half4 col = half4(r.r, g.g, b.b, g.a);\n"
          + "    float spec = smoothstep(0.36, 0.5, -c.y) * (1.0 - smoothstep(0.0, 0.5, abs(c.x)));\n"
          + "    col.rgb += half(spec * 0.45);\n"
          + "    return col;\n"
          + "}\n";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!"com.android.systemui".equals(lpparam.packageName)) return;
        XposedBridge.log(TAG + "loaded in System UI");

        XposedHelpers.findAndHookMethod(View.class, "onAttachedToWindow", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                final View v = (View) param.thisObject;
                final String name = v.getClass().getName();
                if (!isControlCenter(name)) return;
                if (Boolean.TRUE.equals(v.getTag(APPLIED_TAG))) return;

                // Wait for layout so the size is known before deciding.
                v.post(() -> {
                    try {
                        if (Boolean.TRUE.equals(v.getTag(APPLIED_TAG))) return;
                        float density = v.getResources().getDisplayMetrics().density;
                        int screenW = v.getResources().getDisplayMetrics().widthPixels;
                        if (v.getWidth() * 100 < screenW * MIN_WIDTH_PERCENT) return;
                        if (v.getHeight() < MIN_HEIGHT_DP * density) return;
                        applyGlass(v);
                        XposedBridge.log(TAG + "applied to " + name + " " + v.getWidth() + "x" + v.getHeight());
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "error: " + t);
                    }
                });
            }
        });
    }

    private static boolean isControlCenter(String className) {
        String lower = className.toLowerCase();
        return lower.contains("transsion") && lower.contains("controlcenter");
    }

    private static void applyGlass(View v) {
        float density = v.getResources().getDisplayMetrics().density;
        v.setTag(APPLIED_TAG, Boolean.TRUE);

        // Refraction + blur as one render effect (Android 13+ / API 33).
        RuntimeShader shader = new RuntimeShader(AGSL);
        shader.setFloatUniform("size", (float) v.getWidth(), (float) v.getHeight());
        shader.setFloatUniform("strength", REFRACTION);
        RenderEffect refract = RenderEffect.createRuntimeShaderEffect(shader, "content");
        RenderEffect blur = RenderEffect.createBlurEffect(BLUR_RADIUS, BLUR_RADIUS, Shader.TileMode.CLAMP);
        v.setRenderEffect(RenderEffect.createChainEffect(refract, blur));

        // Glossy rim: brighter at the top, fading toward the bottom.
        GradientDrawable rim = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {
                        argb(RIM_ALPHA_TOP),
                        argb(0),
                        argb(RIM_ALPHA_BOTTOM)
                });
        rim.setCornerRadius(CORNER_DP * density);
        rim.setStroke(Math.round(RIM_WIDTH_DP * density), argb(RIM_ALPHA_TOP * 3 / 5));
        v.setForeground(rim);
    }

    private static int argb(int alpha) {
        return (alpha << 24) | 0xFFFFFF;
    }
}
