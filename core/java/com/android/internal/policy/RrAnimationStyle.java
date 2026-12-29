/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.internal.policy;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Handler;
import android.os.PowerManager;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.RotateAnimation;
import android.view.animation.ScaleAnimation;
import android.view.animation.TranslateAnimation;

import com.android.internal.os.BackgroundThread;

/** Shared, bounded RR animation settings and effects. @hide */
public final class RrAnimationStyle {
    public static final String ENABLED = "rr_animation_studio_enabled";
    public static final String WINDOW = "rr_animation_window";
    public static final String WINDOW_EXIT = "rr_animation_window_exit";
    public static final String WINDOW_SPEED = "rr_animation_window_speed";
    public static final String TOAST_IN = "rr_animation_toast_in";
    public static final String TOAST_OUT = "rr_animation_toast_out";
    public static final String TOAST_SPEED = "rr_animation_toast_speed";
    public static final String POWER_IN = "rr_animation_power_in";
    public static final String POWER_OUT = "rr_animation_power_out";
    public static final String POWER_SPEED = "rr_animation_power_speed";
    public static final String POWER_ACTION = "rr_animation_power_action";

    public static final int DEFAULT = 0;
    public static final int ROTATION = 1;
    public static final int FLIP = 2;
    public static final int ZOOM = 3;
    public static final int SLIDE = 4;
    public static final int FADE = 5;
    public static final int BOUNCE = 6;
    public static final int PIXEL_DISSOLVE = 7;
    public static final int FRACTURE = 8;
    public static final int LIQUID_PEEL = 9;
    public static final int GRAVITY_WELL = 10;
    public static final int PRISM_SHIFT = 11;
    public static final int DOMINO = 12;
    public static final int INK_BLEED = 13;
    public static final int TIME_ECHO = 14;

    public static final int MIN_SPEED = 50;
    public static final int MAX_SPEED = 150;
    public static final int DEFAULT_SPEED = 100;
    public static final long WINDOW_DURATION_MS = 400;

    private static final OvershootInterpolator BOUNCE_INTERPOLATOR =
            new OvershootInterpolator(1.2f);

    private static final int[] ACCENT_TONES = {
            android.R.color.system_accent1_100, android.R.color.system_accent1_200,
            android.R.color.system_accent1_300, android.R.color.system_accent1_400,
            android.R.color.system_accent1_500, android.R.color.system_accent1_600};

    private static final String[] KEYS = {ENABLED, WINDOW, WINDOW_EXIT, WINDOW_SPEED, TOAST_IN,
            TOAST_OUT, TOAST_SPEED, POWER_IN, POWER_OUT, POWER_SPEED, POWER_ACTION};

    private static final RuntimeShader[] sMasks = new RuntimeShader[TIME_ECHO + 1];

    private static volatile int[] sWatched;

    private RrAnimationStyle() {}

    /** Select the setting for the foreground transition direction. */
    public static String windowKey(boolean opening) {
        return opening ? WINDOW : WINDOW_EXIT;
    }

    public static void watch(Context context) {
        synchronized (KEYS) {
            if (sWatched != null) return;
            sWatched = new int[KEYS.length];
        }
        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        final Handler handler = BackgroundThread.getHandler();
        final Runnable reload = () -> sWatched = load(app);
        handler.post(() -> {
            if (app.checkSelfPermission(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)
                    != PackageManager.PERMISSION_GRANTED) {
                sWatched = null;
                return;
            }
            final ContentObserver observer = new ContentObserver(handler) {
                @Override
                public void onChange(boolean selfChange) {
                    handler.removeCallbacks(reload);
                    handler.post(reload);
                }
            };
            for (String key : KEYS) {
                app.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(key),
                        false, observer, UserHandle.USER_ALL);
            }
            final IntentFilter filter = new IntentFilter(Intent.ACTION_USER_SWITCHED);
            filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            app.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context receiver, Intent intent) {
                    reload.run();
                }
            }, filter, null, handler);
            reload.run();
        });
    }

    private static int[] load(Context context) {
        final ContentResolver resolver = context.getContentResolver();
        final int[] values = new int[KEYS.length];
        if (Settings.Secure.getIntForUser(resolver, ENABLED, 0, UserHandle.USER_CURRENT) != 1
                || isPowerSave(context)) {
            return values;
        }
        values[0] = 1;
        for (int i = 1; i < KEYS.length; i++) {
            values[i] = configured(resolver, KEYS[i], UserHandle.USER_CURRENT);
        }
        return values;
    }

    private static int index(String key) {
        for (int i = 0; i < KEYS.length; i++) {
            if (KEYS[i].equals(key)) return i;
        }
        throw new IllegalArgumentException(key);
    }

    private static boolean isSpeed(String key) {
        return WINDOW_SPEED.equals(key) || TOAST_SPEED.equals(key) || POWER_SPEED.equals(key);
    }

    private static int configured(ContentResolver resolver, String key, int userId) {
        if (isSpeed(key)) {
            final int speed = Settings.Secure.getIntForUser(resolver, key, DEFAULT_SPEED, userId);
            return Math.max(MIN_SPEED, Math.min(MAX_SPEED, speed));
        }
        final boolean windowExit = WINDOW_EXIT.equals(key);
        int value = Settings.Secure.getIntForUser(resolver, key,
                windowExit ? Integer.MIN_VALUE : DEFAULT, userId);
        // Until the user saves an independent exit style, retain the legacy shared style.
        // An explicit Default (0) is a valid selection and never falls back.
        if (windowExit && value == Integer.MIN_VALUE) {
            value = Settings.Secure.getIntForUser(resolver, WINDOW, DEFAULT, userId);
        }
        return validatedStyle(key, value);
    }

    /** Animation Studio is opt-in; an unset or disabled switch means native animations. */
    public static boolean isEnabled(Context context) {
        final int[] watched = sWatched;
        if (watched != null) return watched[0] == 1;
        return Settings.Secure.getIntForUser(context.getContentResolver(), ENABLED, 0,
                context.getUserId()) == 1 && !isPowerSave(context);
    }

    private static boolean isPowerSave(Context context) {
        return context.getSystemService(PowerManager.class).isPowerSaveMode();
    }

    /** Effective style for every runtime consumer. Previews use configuredStyle instead. */
    public static int style(Context context, String key) {
        final int[] watched = sWatched;
        if (watched != null) return watched[index(key)];
        return isEnabled(context) ? configuredStyle(context, key) : DEFAULT;
    }

    public static int configuredStyle(Context context, String key) {
        return configured(context.getContentResolver(), key, context.getUserId());
    }

    static int validatedStyle(String key, int value) {
        if (isSurfaceStyle(value)) {
            return WINDOW.equals(key) || WINDOW_EXIT.equals(key)
                    || TOAST_IN.equals(key) || TOAST_OUT.equals(key)
                    || POWER_IN.equals(key) || POWER_OUT.equals(key) ? value : DEFAULT;
        }
        if (value < DEFAULT || value > BOUNCE) return DEFAULT;
        if ((TOAST_IN.equals(key) || TOAST_OUT.equals(key))
                && (value == ROTATION || value == FLIP)) return DEFAULT;
        if ((POWER_IN.equals(key) || POWER_OUT.equals(key)) && value == FLIP) return DEFAULT;
        if (POWER_ACTION.equals(key) && value != ZOOM && value != FADE) return DEFAULT;
        return value;
    }

    public static int speed(Context context, String key) {
        final int[] watched = sWatched;
        if (watched == null) return configuredSpeed(context, key);
        final int speed = watched[index(key)];
        return speed == 0 ? DEFAULT_SPEED : speed;
    }

    public static int configuredSpeed(Context context, String key) {
        return configured(context.getContentResolver(), key, context.getUserId());
    }

    public static long duration(long base, int speed) {
        return Math.round(base * 100f / Math.max(MIN_SPEED, Math.min(MAX_SPEED, speed)));
    }

    /** Shared by the Shell window effect and the Remixer preview. Visibility 0..1.
     * A stable cell order makes opening the exact reverse of closing.
     */
    private static android.graphics.RuntimeShader pixelMask() {
        return new android.graphics.RuntimeShader(
                "uniform shader page; uniform float2 size; uniform float visibility;"
                + "half4 main(float2 xy) {"
                + " float cell = max(1., min(size.x, size.y) / 45.);"
                + " float2 id = floor(xy / cell);"
                + " float2 uv = clamp((id + .5) * cell / size, 0., 1.);"
                + " float3 h = fract(id.xyx * .1031);"
                + " h += dot(h, h.yzx + 33.33);"
                + " float noise = fract((h.x + h.y) * h.z);"
                + " float wave = .60 * uv.x + .40 * uv.y + .035 * sin(12.*uv.y + 4.*uv.x);"
                + " float order = clamp((wave + .36 * noise) / 1.36, .02, .98);"
                + " float a = smoothstep(-.02, .02, order + visibility - 1.);"
                + " return page.eval(xy) * half(a); }");
    }

    /** Sample the front and folded back of the same page along a moving curved crease. */
    private static android.graphics.RuntimeShader liquidPeelMask(int accent) {
        android.graphics.RuntimeShader mask = new android.graphics.RuntimeShader(
                "uniform shader page; "
                + "uniform float2 size; "
                + "uniform float visibility; "
                + "layout(color) uniform half4 accent; "
                + "float bell(float v) { return exp(-v*v); } "
                + "half4 main(float2 xy) { "
                + "    if (visibility >= 1.) return page.eval(xy); "
                + "    if (visibility <= 0.) return half4(0.); "
                + "    float t = smoothstep(0., 1., 1. - visibility); "
                + "    float wave = sin(3.141593 * t); "
                + "    float unit = min(size.x, size.y); "
                + "    float nx = .58 + .16 * wave; "
                + "    float2 n = float2(nx, sqrt(1. - nx*nx)); "
                + "    float radius = unit * (.103 + .157 * wave); "
                + "    float base = mix(dot(size, n) + .021*unit, -radius - .042*unit, t); "
                + "    float z = dot(xy, float2(n.y, -n.x)) / unit; "
                + "    float d = dot(xy, n) - base - .09*unit*wave*sin(2.16*z + 4.*t); "
                + "    if (d > radius) return half4(0., 0., 0., .68*exp(-15.*(d-radius)/unit)); "
                + "    float r = d / radius; "
                + "    float angle = asin(clamp(r, 0., 1.)); "
                + "    float back = r > .67546 ? (3.141593-angle)*radius - d "
                + "            : 2.4*radius + (.67546*radius-d)*.76 - d; "
                + "    float2 uv = xy + n*back; "
                + "    float edge = min(size.x-uv.x, size.y-uv.y) / unit; "
                + "    float shine = .275*bell((r-.88)*15.) + .5*bell((r-.998)*160.); "
                + "    if (edge >= 0.) { "
                + "        half4 sheet = page.eval(uv); "
                + "        half4 under = page.eval(xy + n*(.019*unit)); "
                + "        float reflection = exp(-9.*abs(r-.54-.16*sin(3.6*z+6.*t))); "
                + "        float gloss = .17*reflection + shine + .4*bell(edge*300.) + .09*bell((r-.2)*4.); "
                + "        half3 tint = mix(accent.rgb, half3(1.), .12); "
                + "        half3 glass = .32*sheet.rgb + sheet.a*(.51*tint + .17*under.rgb); "
                + "        half3 rgb = glass*(.74+.25*bell((r-.48)*2.6)) + sheet.a*gloss; "
                + "        return half4(min(rgb, half3(sheet.a)), sheet.a); "
                + "    } "
                + "    half4 front = page.eval(xy + n*(angle*radius - max(0.,d))); "
                + "    float bend = max(0.,r); "
                + "    float shade = (1.-.34*bend*bend*bend)*(1.-.36*exp(edge*22.5)); "
                + "    return half4(min(half3(front.a), front.rgb*shade + front.a*shine), front.a); "
                + "}");
        mask.setColorUniform("accent", accent);
        return mask;
    }

    public static int accent(Context context) {
        final float[] hsv = new float[3];
        int best = Color.WHITE;
        float score = -1f;
        for (int id : ACCENT_TONES) {
            final int color = context.getColor(id);
            Color.colorToHSV(color, hsv);
            final float vivid = hsv[1] * hsv[2] + 0.2f * hsv[2];
            if (vivid > score) {
                score = vivid;
                best = color;
            }
        }
        return best;
    }

    /** Inverse radial mapping keeps the opening and closing paths reversible. */
    private static android.graphics.RuntimeShader gravityWellMask(int accent) {
        android.graphics.RuntimeShader mask = new android.graphics.RuntimeShader(
                "uniform shader page; "
                + "uniform float2 size; "
                + "uniform float visibility; "
                + "layout(color) uniform half4 accent; "
                + "float bell(float x) { return exp(-x*x); } "
                + "half4 main(float2 xy) { "
                + "    if (visibility >= 1.) return page.eval(xy); "
                + "    if (visibility <= 0.) return half4(0.); "
                + "    float t = 1. - visibility; "
                + "    float f = smoothstep(0., .91, t); "
                + "    float scale = max(.0005, 1. - f); "
                + "    float unit = min(size.x, size.y) / 720.; "
                + "    float2 p = (xy - .5*size) / unit; "
                + "    float r = length(p); "
                + "    float amp = smoothstep(0., .33, t)*(1.-smoothstep(.74, .99, t)); "
                + "    float core = 54.*amp; "
                + "    half4 face = half4(0.); "
                + "    float edgeLight = 0.; "
                + "    if (r < length(size)*.5*scale/unit + 8. && t < .908) { "
                + "        float q = r / scale; "
                + "        float twist = smoothstep(0., .72, t); "
                + "        float angle = twist*10.8/(1.+q*q/55000.) + f*f*.78; "
                + "        float2 rotated = float2(dot(p,float2(cos(angle),sin(angle))), "
                + "                                dot(p,float2(-sin(angle),cos(angle)))); "
                + "        float2 uv = .5*size + rotated*unit*(1.+1.72*twist*exp(-q/285.))/scale; "
                + "        float2 margins = min(uv, size-uv); "
                + "        float edge = min(margins.x,margins.y)*scale/unit; "
                + "        float fade = 1.-smoothstep(.84,.908,t); "
                + "        if (edge > -1.) { "
                + "            face = page.eval(uv)*half(smoothstep(-1.,1.,edge)*fade); "
                + "            face.rgb *= half(1.-.6*amp*bell(r/143.)); "
                + "        } "
                + "        edgeLight = .38*sin(3.141593*f)*bell(edge/6.)*fade; "
                + "    } "
                + "    if (r > 450.) return face; "
                + "    float hole = amp*smoothstep(-9.,0.,core-r-9.); "
                + "    float rim = amp*bell((r-core)/3.5); "
                + "    float glow = amp*(.57*bell((r-core)/33.)+.25*bell(r/130.)); "
                + "    float flash = bell((t-.89)/.049)*(1.-smoothstep(.95,1.,t)); "
                + "    float point = flash*(2.*bell(r/9.)+.75*bell(r/45.)+.4*bell(p.x/111.)*bell(p.y/2.)); "
                + "    half3 tint = accent.rgb; "
                + "    half4 base = mix(face,half4(tint*.06,1.),half(hole)); "
                + "    half power = half(glow + edgeLight + 1.5*rim + point); "
                + "    half3 light = tint*power + half3(.38*rim+.36*point); "
                + "    half a = max(base.a, min(1.,max(light.r,max(light.g,light.b)))); "
                + "    return half4(min(half3(a),base.rgb+light),a); "
                + "}");
        mask.setColorUniform("accent", accent);
        return mask;
    }

    /** Refract three page samples along a diagonal and collapse them into an accent beam. */
    private static android.graphics.RuntimeShader prismShiftMask(int accent) {
        android.graphics.RuntimeShader mask = new android.graphics.RuntimeShader(
                "uniform shader page; "
                + "uniform float2 size; "
                + "uniform float visibility; "
                + "layout(color) uniform half4 accent; "
                + "float bell(float x) { return exp(-x*x); } "
                + "half4 band(float2 pos, float shift, float bend, float bottom, float height, float line) { "
                + "    float y = pos.y - shift; "
                + "    float weight = smoothstep(-.003,.003,y-line)*(1.-smoothstep(0.,.004,y-bottom)); "
                + "    float2 uv = float2(pos.x+shift*.52+bend, 1.-(bottom-y)/height+bend*.28); "
                + "    return page.eval(clamp(uv*size, float2(.5), size-.5))*half(weight); "
                + "} "
                + "half4 main(float2 xy) { "
                + "    if (visibility >= 1.) return page.eval(xy); "
                + "    if (visibility <= 0.) return half4(0.); "
                + "    float2 pos = xy/size; "
                + "    float t = 1.-visibility; "
                + "    float travel = smoothstep(.08,.84,t); "
                + "    float split = smoothstep(0.,.23,t)*(1.-smoothstep(.68,.89,t)); "
                + "    float light = smoothstep(0.,.24,t)*(1.-smoothstep(.84,1.,t)); "
                + "    float line = .5+(.5-pos.x)*.405-.76*(1.-travel)+.145*smoothstep(.78,1.,t); "
                + "    float d = pos.y-line; "
                + "    float h = 1.-smoothstep(.37,.85,t); "
                + "    float bottom = mix(line,1.,h); "
                + "    half4 face = half4(0.); "
                + "    if (t < .87 && d > -.045 && pos.y < bottom+.045) { "
                + "        float lens = bell(d/.097); "
                + "        float spread = split*(.005+.029*lens+.0036*bell(d/.22)); "
                + "        float bend = split*(.066*lens-.035*bell((d-.05)/.033)); "
                + "        float height = max(h,.004); "
                + "        half4 left = band(pos,-spread,bend,bottom,height,line); "
                + "        half4 mid = band(pos,0.,bend,bottom,height,line); "
                + "        half4 right = band(pos,spread,bend,bottom,height,line); "
                + "        face = half4(left.r,mid.g,right.b,max(left.a,max(mid.a,right.a))); "
                + "        face *= half(1.-smoothstep(.77,.87,t)); "
                + "    } "
                + "    if (abs(d) > .32) return face; "
                + "    half3 tint = accent.rgb; "
                + "    half3 opposite = half3(1.)-tint; "
                + "    half3 glow = tint*(.48*bell((d+.027)/.033)+.55*bell((d+.011)/.0065) "
                + "            +.15*bell(d/.19)) + opposite*.69*bell((d-.014)/.009) "
                + "            + tint.brg*.45*bell((d+.041)/.01); "
                + "    glow += half3(.85*bell(d/.0036)+.27*bell(d/.019)); "
                + "    half3 rgb = min(half3(1.),face.rgb+half(light)*glow); "
                + "    return half4(rgb,max(face.a,max(rgb.r,max(rgb.g,rgb.b)))); "
                + "}");
        mask.setColorUniform("accent", accent);
        return mask;
    }

    /** Project one tile per fragment. The same forty tiles tip in reverse on entry. */
    private static android.graphics.RuntimeShader dominoMask(int accent) {
        android.graphics.RuntimeShader mask = new android.graphics.RuntimeShader(
                "uniform shader page; "
                + "uniform float2 size; "
                + "uniform float visibility; "
                + "layout(color) uniform half4 accent; "
                + "half4 main(float2 xy) { "
                + "    if (visibility >= 1.) return page.eval(xy); "
                + "    if (visibility <= 0.) return half4(0.); "
                + "    float2 grid = size.x > size.y ? float2(8.,5.) : float2(5.,8.); "
                + "    float2 cell = size / grid; "
                + "    float2 id = floor(xy / cell); "
                + "    float delay = .59 * dot(id, float2(1.21,1.)) / dot(grid-1.,float2(1.21,1.)); "
                + "    float u = (1.-visibility-delay) / .41; "
                + "    if (u <= 0.) return page.eval(xy); "
                + "    if (u >= 1.) return half4(0.); "
                + "    float2 local = xy / cell - id; "
                + "    float angle = 1.5707963*smoothstep(0.,.88,u); "
                + "    float s = sin(angle); "
                + "    float c = max(0.,cos(angle)); "
                + "    float drop = smoothstep(.73,1.,u); "
                + "    float scale = 1.-.12*s-.35*drop; "
                + "    float bottom = 1.-.29*s; "
                + "    float lip = .069*s*scale; "
                + "    float top = bottom-c*scale/(1.+.355*s); "
                + "    float v = bottom-local.y; "
                + "    float z = clamp(v / max(.0001,c*scale-.355*v*s),0.,1.); "
                + "    float width = scale/(1.+.355*z*s); "
                + "    float x = local.x-.5; "
                + "    float dx = (.5*width-abs(x))*cell.x; "
                + "    float dy = min(local.y-top,v+lip)*cell.y; "
                + "    float cover = mix(1.,clamp(min(dx,dy)+.5,0.,1.),smoothstep(0.,.08,s)); "
                + "    float2 gap = max(float2(0.),float2(abs(x-.035*s)-.45*scale, "
                + "            abs(local.y-.5*(top+bottom+lip)-.104*s)-.5*(bottom+lip-top))); "
                + "    float shadow = .72*s*max(0.,1.-40.*dot(gap,gap)); "
                + "    half4 tile; "
                + "    if (v < 0.) { "
                + "        float q = clamp(-v/max(.0001,lip),0.,1.); "
                + "        tile = half4(mix(accent.rgb*half(1.-.37*q),half3(1.),half(.40*exp(-25.*q*q))),1.); "
                + "    } else { "
                + "        float2 uv = (id+float2(.5+x/width,1.-z))*cell; "
                + "        tile = page.eval(clamp(uv,id*cell+.5,(id+1.)*cell-.5)); "
                + "        float shine = (u-.34)*9.-z*1.8; "
                + "        tile.rgb = min(half3(tile.a),tile.rgb*half(1.-s*(.31+.28*z)) "
                + "                +half(tile.a*.125*exp(-shine*shine))); "
                + "    } "
                + "    half4 result = mix(half4(0.,0.,0.,shadow),tile,half(cover)); "
                + "    return result*half(1.-drop); "
                + "}");
        mask.setColorUniform("accent", accent);
        return mask;
    }

    /** Shared liquid contour, edge refraction and accent for Shell and Animation Studio. */
    private static android.graphics.RuntimeShader inkBleedMask(int accent) {
        android.graphics.RuntimeShader mask = new android.graphics.RuntimeShader(
                "uniform shader page; "
                + "uniform float2 size; "
                + "uniform float visibility; "
                + "layout(color) uniform half4 accent; "
                + "float bell(float v) { return exp(-v*v); } "
                + "float3 drops(float2 p, float spacing, float t, float seed, float limit) { "
                + "    float2 id = clamp(floor(p/spacing+.5),float2(-limit),float2(limit)); "
                + "    float3 h = fract(id.xyx*.1031+seed); "
                + "    h += dot(h,h.yzx+33.33); "
                + "    h = fract((h.xxy+h.yzz)*h.zyx); "
                + "    float2 v = p-spacing*(id+.32*(h.xy-.5)); "
                + "    float radius = spacing*(.08+.21*h.z)*(1.-smoothstep(.42,.79,t)); "
                + "    return float3(length(v)-radius, v/max(.001,length(v))); "
                + "} "
                + "float3 joinInk(float3 a, float3 b, float k) { "
                + "    float f = clamp(.5+.5*(b.x-a.x)/k,0.,1.); "
                + "    return mix(b,a,f)-float3(k*f*(1.-f),0.,0.); "
                + "} "
                + "half4 main(float2 xy) { "
                + "    if (visibility >= 1.) return page.eval(xy); "
                + "    if (visibility <= 0.) return half4(0.); "
                + "    float t = 1.-visibility; "
                + "    float f = smoothstep(0.,.92,t); "
                + "    float unit = min(size.x,size.y); "
                + "    float2 p = (xy-.5*size)/mix(.5*size,float2(.5*unit),f); "
                + "    float wave = sin(3.141593*f); "
                + "    float r = .086+1.55*(1.-f)*(1.-.42*f)-.10*smoothstep(.91,1.,t); "
                + "    float2 a = p*float2(8.,6.)+float2(4.,3.)*t; "
                + "    float2 b = p*float2(14.,-9.); "
                + "    float wobble = .11*sin(a.x)*sin(a.y)+.09*sin(7.*p.y-3.*t)+.045*cos(b.x+b.y+6.*t); "
                + "    float3 field = float3(length(p)-r+wave*wobble,p/max(.001,length(p))); "
                + "    if (t < .79 && field.x > -.12) { "
                + "        float stepSize = .48*(1.-.85*smoothstep(.26,.83,t)); "
                + "        float3 big = drops(p,stepSize,t,.13,2.); "
                + "        float3 small = drops(p+.063,stepSize*.52,t,.71,4.); "
                + "        float fade = smoothstep(.63,.79,t); "
                + "        float3 beads = joinInk(big,small,.025); "
                + "        beads.x += .16*fade; "
                + "        field = joinInk(field,beads,.09*(1.-fade)+.001); "
                + "    } "
                + "    float d = field.x; "
                + "    if (d > .09) return half4(0.); "
                + "    float tint = smoothstep(.45,.84,t); "
                + "    if (d < -.18 && tint == 0.) return page.eval(xy); "
                + "    float glow = bell(d/.026); "
                + "    float shine = clamp(.5-dot(field.yz,float2(.30,.40)),0.,1.); "
                + "    float edge = bell((d+.011)/.034); "
                + "    float2 uv = xy-field.yz*(.021*unit*bell(d/.058)); "
                + "    half4 face = page.eval(clamp(uv,float2(.5),size-.5)); "
                + "    half3 liquid = accent.rgb*half(.6+.65*shine); "
                + "    half3 rgb = mix(face.rgb,liquid*face.a,half(min(1.,edge+tint))); "
                + "    rgb += half3(face.a*shine*(.84*shine*bell((d+.011)/.005)+.16*edge)); "
                + "    half4 ink = half4(min(rgb,half3(face.a)),face.a); "
                + "    half4 shadow = half4(accent.rgb*.16,.34)*half(glow); "
                + "    float aa = 1.5/unit; "
                + "    return mix(ink,shadow,half(smoothstep(-aa,aa,d)))*half(1.-smoothstep(.975,1.,t)); "
                + "}");
        mask.setColorUniform("accent", accent);
        return mask;
    }

    /** Project the page and three delayed copies from one input, reversing on entry. */
    private static RuntimeShader timeEchoMask(int accent) {
        RuntimeShader mask = new RuntimeShader(
                "uniform shader page; "
                + "uniform float2 size; "
                + "uniform float visibility; "
                + "layout(color) uniform half4 accent; "
                + "float bell(float v) { return exp(-v*v); } "
                + "half4 echoLayer(float2 xy, float t, float wave, float2 tilt, float j) { "
                + "    float z = smoothstep(0., .68, t-.081*j); "
                + "    if (z >= 1.) return half4(0.); "
                + "    float2 center = size*(.5+wave*float2(.156-.107*j,-.037+.029*j)); "
                + "    float2 delta = xy-center; "
                + "    float depth = tilt.x - delta.x*tilt.y/(2.03*size.x); "
                + "    float scale = (1.-z)*tilt.x/max(.01,depth); "
                + "    float2 local = delta/(scale*float2(tilt.x,1.)); "
                + "    float unit = min(size.x,size.y); "
                + "    float radius = .058*unit*wave; "
                + "    float2 q = abs(local)-.5*size+radius; "
                + "    float dist = (min(max(q.x,q.y),0.)+length(max(q,0.))-radius)*scale; "
                + "    float stroke = max(.65,.0025*unit); "
                + "    if (dist > 18.*stroke) return half4(0.); "
                + "    float fade = 1.-smoothstep(.86,1.,z); "
                + "    float trail = j > 0. ? smoothstep(0.,.21,t) : wave; "
                + "    float opacity = j > 0. ? (.65-.115*j)*trail : 1.; "
                + "    half4 src = page.eval(clamp(local+.5*size,float2(.5),size-.5)); "
                + "    if (j > 0.) { "
                + "        src.rgb = src.rgb*(.28+.5*accent.rgb)+.2*src.a*accent.rgb; "
                + "    } else { "
                + "        src.rgb = mix(src.rgb,src.a*accent.rgb,half(.12*sin(3.141593*z))); "
                + "    } "
                + "    half4 layer = src*half(opacity*clamp(.5-dist,0.,1.)); "
                + "    float rim = bell(dist/stroke); "
                + "    float halo = bell(dist/(6.*stroke)); "
                + "    half3 light = (accent.rgb*(.95*rim+.35*halo)+half3(.44*rim))*half(trail); "
                + "    half3 rgb = min(half3(1.),layer.rgb+light); "
                + "    return half4(rgb,max(layer.a,max(rgb.r,max(rgb.g,rgb.b))))*half(fade); "
                + "} "
                + "half4 main(float2 xy) { "
                + "    if (visibility >= 1.) return page.eval(xy); "
                + "    if (visibility <= 0.) return half4(0.); "
                + "    float t = 1.-visibility; "
                + "    float wave = sin(3.141593*smoothstep(0.,.92,t)); "
                + "    float2 tilt = float2(cos(.86*wave),sin(.86*wave)); "
                + "    half4 result = half4(0.); "
                + "    for (int i=0; i<4; ++i) { "
                + "        result += (1.-result.a)*echoLayer(xy,t,wave,tilt,float(i)); "
                + "        if (result.a >= 1.) break; "
                + "    } "
                + "    float2 p = (xy-.5*size)*720./min(size.x,size.y); "
                + "    float flash = bell((t-.891)/.046)*(1.-smoothstep(.94,1.,t)); "
                + "    float point = 1.8*bell(length(p)/9.)+.85*bell(length(p)/42.) "
                + "            +.5*bell(p.x/119.)*bell(p.y/1.9); "
                + "    half3 rgb = min(half3(1.),result.rgb+(accent.rgb+.21)*half(flash*point)); "
                + "    return half4(rgb,max(result.a,max(rgb.r,max(rgb.g,rgb.b)))); "
                + "}");
        mask.setColorUniform("accent", accent);
        return mask;
    }

    /** Surface-safe affine effects (no perspective matrix on SurfaceControl). */
    public static Animation windowAnimation(int style, boolean enter, int speed) {
        AnimationSet set = new AnimationSet(false);
        long duration = duration(WINDOW_DURATION_MS, speed);
        Animation alpha = new AlphaAnimation(enter ? 0f : 1f, enter ? 1f : 0f);
        alpha.setInterpolator(enter ? new DecelerateInterpolator()
                : new AccelerateInterpolator());
        alpha.setDuration(duration);
        set.addAnimation(alpha);

        Animation motion = null;
        final int rel = Animation.RELATIVE_TO_SELF;
        switch (style) {
            case ROTATION:
                motion = new RotateAnimation(enter ? -28f : 0f, enter ? 0f : 28f,
                        rel, 0.5f, rel, 0.5f);
                break;
            case FLIP:
                motion = new ScaleAnimation(enter ? 0.12f : 1f, enter ? 1f : 0.12f,
                        1f, 1f, rel, 0.5f, rel, 0.5f);
                break;
            case ZOOM:
            case BOUNCE:
                float scale = style == BOUNCE ? 0.78f : 0.84f;
                motion = new ScaleAnimation(enter ? scale : 1f, enter ? 1f : scale,
                        enter ? scale : 1f, enter ? 1f : scale, rel, 0.5f, rel, 0.5f);
                break;
            case SLIDE:
                motion = new TranslateAnimation(rel, 0f, rel, 0f,
                        rel, enter ? 0.20f : 0f, rel, enter ? 0f : 0.20f);
                break;
            default:
                break;
        }
        if (motion != null) {
            motion.setDuration(duration);
            motion.setInterpolator(style == BOUNCE && enter
                    ? new OvershootInterpolator(1.2f)
                    : enter ? new DecelerateInterpolator() : new AccelerateInterpolator());
            set.addAnimation(motion);
        }
        return set;
    }

    /** Keep the background activity opaque while the foreground is animated. */
    public static Animation stationaryWindow(int speed) {
        Animation animation = new AlphaAnimation(1f, 1f);
        animation.setDuration(duration(WINDOW_DURATION_MS, speed));
        return animation;
    }

    /** Apply a view effect at visibility progress p (0 = hidden, 1 = shown). */
    public static void applyViewProgress(View view, int style, float p, boolean enter,
            float slidePx) {
        p = Math.max(0f, Math.min(1f, p));
        float hidden = 1f - p;
        view.setAlpha(p);
        view.setTranslationX(0f);
        view.setTranslationY(style == SLIDE ? slidePx * hidden : 0f);
        view.setRotation(style == ROTATION ? (enter ? -28f : 28f) * hidden : 0f);
        float scale = 1f;
        if (style == ZOOM || style == DEFAULT) scale = 1f - 0.16f * hidden;
        if (style == BOUNCE) {
            scale = 1f - 0.22f * hidden;
            if (enter) scale = 0.78f + 0.22f
                    * BOUNCE_INTERPOLATOR.getInterpolation(p);
        }
        view.setScaleX(style == FLIP ? 1f - 0.88f * hidden : scale);
        view.setScaleY(scale);
    }

    /** Fracture and Pixel Dissolve reveal the destination by breaking apart the old page. */
    public static boolean destroysOutgoingWindow(int style) {
        return style == FRACTURE || style == PIXEL_DISSOLVE;
    }

    public static boolean isSurfaceStyle(int style) {
        return style >= PIXEL_DISSOLVE && style <= TIME_ECHO;
    }

    // Use the live view as the shader input. Toast roots have no parent overlay and
    // drawing a hardware-backed icon into a software bitmap can fail.
    private static RuntimeShader viewFractureMask() {
        return new RuntimeShader(
                "uniform shader page; "
                + "uniform float2 size; "
                + "uniform float visibility; "
                + "half4 shard(float2 pt, float2 id, float2 grid, float side) { "
                + "    float2 center = (id + side/3.) / grid; "
                + "    float seed = fract(dot(id,float2(.387,.731))+.423*side); "
                + "    float2 delta = center - float2(.46,.44); "
                + "    float delay = .32*length(delta)+.06*seed; "
                + "    float u = clamp((1.-visibility-delay)/(1.-delay),0.,1.); "
                + "    float spin = (seed-.5)*3.9*u; "
                + "    float2 p = pt-center-delta*u*sqrt(u)*1.7; "
                + "    float2 q = float2(dot(p,float2(cos(spin),sin(spin))), "
                + "                      dot(p,float2(-sin(spin),cos(spin)))); "
                + "    q /= float2(max(.08,cos(u*(.8+seed))),1.)*(1.-.45*u); "
                + "    float2 uv = center+q; "
                + "    float2 cell = uv*grid-id; "
                + "    if (side > 1.) cell = 1.-cell; "
                + "    float edge = min(min(cell.x,cell.y),1.-cell.x-cell.y); "
                + "    if (edge < 0.) return half4(0.); "
                + "    half4 color = page.eval(uv*size); "
                + "    float rim = (1.-smoothstep(0.,.024,edge))*min(1.,8.*u); "
                + "    color.rgb = mix(color.rgb,half3(color.a),half(.8*rim)); "
                + "    return color*half(1.-smoothstep(.6,1.,u)); "
                + "} "
                + "half4 main(float2 xy) { "
                + "    if (visibility <= 0.) return half4(0.); "
                + "    if (visibility >= 1.) return page.eval(xy); "
                + "    float2 grid = size.x > size.y ? float2(6.,4.) : float2(4.,6.); "
                + "    float2 pt = xy/size; "
                + "    float2 id = floor(pt*grid); "
                + "    half4 a = shard(pt,id,grid,1.); "
                + "    return a + (1.-a.a)*shard(pt,id,grid,2.); "
                + "}");
    }

    private static final class NoPage {
        static final Shader SHADER = new BitmapShader(
                Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8),
                Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
    }

    public static boolean usesAccent(int style) {
        return style >= LIQUID_PEEL && style <= TIME_ECHO;
    }

    public static RuntimeShader obtainMask(int style, int accent) {
        RuntimeShader mask;
        synchronized (sMasks) {
            mask = sMasks[style];
            sMasks[style] = null;
        }
        if (mask == null) return newMask(style, accent);
        if (usesAccent(style)) mask.setColorUniform("accent", accent);
        return mask;
    }

    public static void recycleMask(int style, RuntimeShader mask) {
        mask.setInputShader("page", NoPage.SHADER);
        synchronized (sMasks) {
            sMasks[style] = mask;
        }
    }

    private static RuntimeShader newMask(int style, int accent) {
        switch (style) {
            case PIXEL_DISSOLVE: return pixelMask();
            case FRACTURE: return viewFractureMask();
            case LIQUID_PEEL: return liquidPeelMask(accent);
            case GRAVITY_WELL: return gravityWellMask(accent);
            case PRISM_SHIFT: return prismShiftMask(accent);
            case DOMINO: return dominoMask(accent);
            case INK_BLEED: return inkBleedMask(accent);
            case TIME_ECHO: return timeEchoMask(accent);
            default: throw new IllegalArgumentException("Unknown view animation " + style);
        }
    }

    /** Bind to the host animator so dismissal, dimming and cancellation stay synchronized. */
    public static void bindViewMask(ValueAnimator animator, View view, int style, boolean enter) {
        class Mask extends AnimatorListenerAdapter implements ValueAnimator.AnimatorUpdateListener {
            private RuntimeShader mMask;
            private boolean mFailed;
            private int mWidth, mHeight;

            @Override
            public void onAnimationStart(Animator animation) {
                mFailed = false;
                view.setAlpha(enter ? 0f : 1f);
            }

            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float p = animation.getAnimatedFraction();
                float visibility = enter ? p : 1f - p;
                // ToastUI can start before addView. Wait for a measured animation frame.
                int w = view.getWidth();
                int h = view.getHeight();
                if (mFailed || w == 0 || h == 0 || !view.isHardwareAccelerated()) {
                    view.setAlpha(visibility);
                    return;
                }
                try {
                    if (mMask == null) {
                        mMask = obtainMask(style,
                                usesAccent(style) ? accent(view.getContext()) : 0);
                    }
                    if (w != mWidth || h != mHeight) {
                        mMask.setFloatUniform("size", w, h);
                        mWidth = w;
                        mHeight = h;
                    }
                    mMask.setFloatUniform("visibility", visibility);
                    view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(mMask, "page"));
                    view.setAlpha(1f);
                } catch (RuntimeException e) {
                    mFailed = true;
                    clear();
                    view.setAlpha(visibility);
                    android.util.Log.w("RrAnimationStyle", "Using view fade for " + style, e);
                }
            }

            private void clear() {
                if (mMask != null) {
                    view.setRenderEffect(null);
                    recycleMask(style, mMask);
                }
                mMask = null;
                mWidth = mHeight = 0;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                clear();
                view.setAlpha(enter ? 1f : 0f);
            }
        }
        Mask mask = new Mask();
        animator.addListener(mask);
        animator.addUpdateListener(mask);
    }

    public static Animator viewAnimator(View view, int style, boolean enter, long duration,
            float slidePx) {
        ValueAnimator animator = ValueAnimator.ofFloat(enter ? 0f : 1f, enter ? 1f : 0f);
        animator.setDuration(duration);
        if (isSurfaceStyle(style)) {
            animator.setInterpolator(new android.view.animation.LinearInterpolator());
            bindViewMask(animator, view, style, enter);
            return animator;
        }
        animator.setInterpolator(enter ? new DecelerateInterpolator()
                : new AccelerateInterpolator());
        animator.addUpdateListener(value -> applyViewProgress(view, style,
                (float) value.getAnimatedValue(), enter, slidePx));
        return animator;
    }

    /** Non-blocking press feedback; never delay or replace an action's click listener. */
    public static void configureAction(View view, int style) {
        if (style != ZOOM && style != FADE) return;
        StateListAnimator animator = new StateListAnimator();
        animator.addState(new int[] {android.R.attr.state_pressed, android.R.attr.state_enabled},
                actionAnimator(view, style, true));
        animator.addState(new int[0], actionAnimator(view, style, false));
        view.setStateListAnimator(animator);
    }

    private static Animator actionAnimator(View view, int style, boolean pressed) {
        Animator animator;
        if (style == FADE) {
            animator = ObjectAnimator.ofFloat(view, View.ALPHA, pressed ? 0.62f : 1f);
        } else {
            AnimatorSet set = new AnimatorSet();
            float scale = pressed ? 0.92f : 1f;
            set.playTogether(ObjectAnimator.ofFloat(view, View.SCALE_X, scale),
                    ObjectAnimator.ofFloat(view, View.SCALE_Y, scale));
            animator = set;
        }
        animator.setDuration(pressed ? 90 : 140);
        return animator;
    }
}
