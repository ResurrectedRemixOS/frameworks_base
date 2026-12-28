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
import android.content.Context;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Binder;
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

/** Shared, bounded RR animation settings and effects. @hide */
public final class RrAnimationStyle {
    public static final String ENABLED = "rr_animation_studio_enabled";
    public static final String WINDOW_ENABLED = "rr_animation_window_enabled";
    public static final String TOAST_ENABLED = "rr_animation_toast_enabled";
    public static final String POWER_ENABLED = "rr_animation_power_enabled";
    public static final String DIALOG_ENABLED = "rr_animation_dialog_enabled";
    public static final String WINDOW = "rr_animation_window";
    public static final String WINDOW_EXIT = "rr_animation_window_exit";
    public static final String WINDOW_SPEED = "rr_animation_window_speed";
    public static final String TOAST_IN = "rr_animation_toast_in";
    public static final String TOAST_OUT = "rr_animation_toast_out";
    public static final String TOAST_SPEED = "rr_animation_toast_speed";
    public static final String DIALOG_IN = "rr_animation_dialog_in";
    public static final String DIALOG_OUT = "rr_animation_dialog_out";
    public static final String DIALOG_SPEED = "rr_animation_dialog_speed";
    public static final int DIALOG_ENTER_MS = 260;
    public static final int DIALOG_EXIT_MS = 200;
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
    public static final int PULSE_COLLAPSE = 15;
    public static final int RESURRECTION_RIFT = 16;
    public static final int HEARTBEAT_SHOCKWAVE = 17;
    public static final int PHOENIX = 18;
    public static final int RESURRECTION = 19;
    public static final int RR_ECLIPSE = 20;
    public static final int NEURAL_SURGE = 21;
    public static final int FLATLINE = 22;
    public static final int QUANTUM_STITCH = 23;
    public static final int RR_OVERDRIVE = 24;
    public static final int SINGULARITY = 25;
    public static final int UNICORN_RUSH = 26;
    public static final int HORN_SPLIT = 27;
    public static final int KANGBOW = 28;
    public static final int UNICORN_DUST = 29;
    public static final int UNICORN_GATE = 30;
    public static final int MANE_WAVE = 31;
    public static final int STARDUST_SPIRAL = 32;
    public static final int KANG_CROWN = 33;
    public static final int SLIM_PIE = 34;
    public static final int SIDEBAR_STACK = 35;
    public static final int REAL_DARK = 36;
    public static final int SLIM_RIBBON = 37;

    public static final int MIN_SPEED = 25;
    public static final int MAX_SPEED = 150;
    public static final int DEFAULT_SPEED = 100;
    public static final long WINDOW_DURATION_MS = 400;

    private static final OvershootInterpolator BOUNCE_INTERPOLATOR =
            new OvershootInterpolator(1.2f);

    private RrAnimationStyle() {}

    /** Select the setting for the foreground transition direction. */
    public static String windowKey(boolean opening) {
        return opening ? WINDOW : WINDOW_EXIT;
    }

    /** Animation Studio is opt-in; an unset or disabled switch means native animations. */
    public static boolean isEnabled(Context context, int userId) {
        return read(context, ENABLED, 0, userId) == 1;
    }

    static String categoryKey(String key) {
        if (WINDOW.equals(key) || WINDOW_EXIT.equals(key)) return WINDOW_ENABLED;
        if (TOAST_IN.equals(key) || TOAST_OUT.equals(key)) return TOAST_ENABLED;
        if (POWER_IN.equals(key) || POWER_OUT.equals(key) || POWER_ACTION.equals(key)) {
            return POWER_ENABLED;
        }
        if (DIALOG_IN.equals(key) || DIALOG_OUT.equals(key)) return DIALOG_ENABLED;
        return null;
    }

    // Existing installations keep their choices until a category is explicitly disabled.
    public static boolean categoryEnabled(Context context, String key, int userId) {
        String toggle = categoryKey(key);
        return toggle != null && read(context, toggle, 1, userId) == 1;
    }

    public static boolean active(Context context, String key, int userId) {
        return isEnabled(context, userId) && categoryEnabled(context, key, userId);
    }

    /** Effective style for every runtime consumer. Previews use configuredStyle instead. */
    public static int style(Context context, String key, int userId) {
        return active(context, key, userId) ? configuredStyle(context, key, userId) : DEFAULT;
    }

    public static int configuredStyle(Context context, String key, int userId) {
        final boolean windowExit = WINDOW_EXIT.equals(key);
        int value = read(context, key, windowExit ? Integer.MIN_VALUE : DEFAULT, userId);
        // Until the user saves an independent exit style, retain the legacy shared style.
        // An explicit Default (0) is a valid selection and never falls back.
        if (windowExit && value == Integer.MIN_VALUE) {
            value = read(context, WINDOW, DEFAULT, userId);
        }
        return validatedStyle(key, value);
    }

    static int validatedStyle(String key, int value) {
        if (value < DEFAULT || value > SLIM_RIBBON) return DEFAULT;
        // Each editor owns its own direction keys. A button press is never a menu transition.
        if (POWER_ACTION.equals(key)) return value == ZOOM || value == FADE ? value : DEFAULT;
        return WINDOW.equals(key) || WINDOW_EXIT.equals(key)
                || TOAST_IN.equals(key) || TOAST_OUT.equals(key)
                || DIALOG_IN.equals(key) || DIALOG_OUT.equals(key)
                || POWER_IN.equals(key) || POWER_OUT.equals(key) ? value : DEFAULT;
    }

    public static int speed(Context context, String key, int userId) {
        int value = read(context, key, DEFAULT_SPEED, userId);
        return Math.max(minimumSpeed(key), Math.min(MAX_SPEED, value));
    }

    private static int read(Context context, String key, int defaultValue, int userId) {
        final long identity = Binder.clearCallingIdentity();
        try {
            return Settings.Secure.getIntForUser(context.getContentResolver(), key,
                    defaultValue, userId);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /** Keep quarter speed when it fits the 1500 ms budget before system scaling. */
    static int minimumSpeed(long base) {
        return base > 1500L * MIN_SPEED / 100 ? 50 : MIN_SPEED;
    }

    public static int minimumSpeed(String key) {
        return WINDOW_SPEED.equals(key) ? minimumSpeed(WINDOW_DURATION_MS) : MIN_SPEED;
    }

    public static long duration(long base, int speed) {
        return Math.round(base * 100f / Math.max(minimumSpeed(base), Math.min(MAX_SPEED, speed)));
    }

    /** Shared by the Shell window effect and the Remixer preview. Visibility 0..1.
     * A stable cell order makes opening the exact reverse of closing.
     */
    public static android.graphics.RuntimeShader pixelMask() {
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
                + " if (a == 0.) return half4(0.); "
                + " return page.eval(xy) * half(a); }");
    }

    /** Sample the front and folded back of the same page along a moving curved crease. */
    public static android.graphics.RuntimeShader liquidPeelMask() {
        return new android.graphics.RuntimeShader(
                "uniform shader page; "
                + "uniform float2 size; "
                + "uniform float visibility; "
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
                + "        half3 tint = half3(.937, .51, .678); "
                + "        half3 glass = .32*sheet.rgb + sheet.a*(.51*tint + .17*under.rgb); "
                + "        half3 rgb = glass*(.74+.25*bell((r-.48)*2.6)) + sheet.a*gloss; "
                + "        return half4(min(rgb, half3(sheet.a)), sheet.a); "
                + "    } "
                + "    half4 front = page.eval(xy + n*(angle*radius - max(0.,d))); "
                + "    float bend = max(0.,r); "
                + "    float shade = (1.-.34*bend*bend*bend)*(1.-.36*exp(edge*22.5)); "
                + "    return half4(min(half3(front.a), front.rgb*shade + front.a*shine), front.a); "
                + "}");
    }

    /** Same system palette tone that seeds Remixer's artwork. Read once for each run. */
    public static int gravityAccent(Context context) {
        return context.getColor(android.R.color.system_accent1_500);
    }

    /** Inverse radial mapping keeps the opening and closing paths reversible. */
    public static android.graphics.RuntimeShader gravityWellMask(int accent) {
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
    public static android.graphics.RuntimeShader prismShiftMask(int accent) {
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
    public static android.graphics.RuntimeShader dominoMask(int accent) {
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
    public static android.graphics.RuntimeShader inkBleedMask(int accent) {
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
    public static RuntimeShader timeEchoMask(int accent) {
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
                + "    half4 src = half4(0.); "
                + "    if (dist < .5) { src = page.eval(clamp(local+.5*size,float2(.5),size-.5)); } "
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

    /** Match Remixer AccentController.current() for the active user, once per animation. */
    public static int signatureAccent(Context context) {
        final long identity = Binder.clearCallingIdentity();
        try {
            String theme = Settings.Secure.getStringForUser(context.getContentResolver(),
                    Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES,
                    android.os.UserHandle.USER_CURRENT);
            return signatureColor(theme, gravityAccent(context));
        } catch (SecurityException e) {
            return gravityAccent(context);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    static int signatureColor(String theme, int fallback) {
        if (theme == null) return fallback;
        try {
            org.json.JSONObject values = new org.json.JSONObject(theme);
            if (!"preset".equals(values.optString("android.theme.customization.color_source"))) {
                return fallback;
            }
            String hex = values.optString("android.theme.customization.system_palette", "");
            if (hex.isEmpty()) return fallback;
            return android.graphics.Color.parseColor(hex.startsWith("#") ? hex : "#" + hex)
                    | 0xff000000;
        } catch (org.json.JSONException | IllegalArgumentException e) {
            return fallback;
        }
    }

    public static boolean isSignatureStyle(int style) {
        return style >= PULSE_COLLAPSE && style <= SLIM_RIBBON;
    }

    // Both surfaces and views supply the same page, source dimensions and visibility.
    private static final String SIGNATURE_START =
            "uniform shader page; "
            + "uniform float2 size; "
            + "uniform float visibility; "
            + "layout(color) uniform half4 accent; "
            + "float bell(float v) { return exp(-v*v); } "
            + "float grain(float x) { "
            + "    float3 b = fract(float3(x)*.1031); "
            + "    b += dot(b,b.yzx+33.33); "
            + "    return fract((b.x+b.y)*b.z); "
            + "} "
            + "float2 seedPair(float2 a) { "
            + "    float3 b = fract(a.xyx*float3(.1031,.1030,.0973)); "
            + "    b += dot(b,b.yzx+33.33); "
            + "    return fract((b.xx+b.yz)*b.zy); "
            + "} "
            + "float fieldAt(float2 x) { "
            + "    float2 i = floor(x), f = fract(x); "
            + "    f = f*f*(3.-2.*f); "
            + "    float a = mix(seedPair(i).x,seedPair(i+float2(1.,0.)).x,f.x); "
            + "    float b = mix(seedPair(i+float2(0.,1.)).x,seedPair(i+1.).x,f.x); "
            + "    return mix(a,b,f.y); "
            + "} "
            + "float jag(float x) { return mix(grain(floor(x)),grain(floor(x)+1.),fract(x)); } "
            + "float sparks(float2 p) { "
            + "    float2 id = floor(p); "
            + "    float r = grain(id.x+71.*id.y); "
            + "    float2 u = fract(p)-.14-.72*float2(r,grain(id.y+37.*id.x)); "
            + "    return smoothstep(.7,.96,r)*bell(length(u*float2(1.,.56))/.052); "
            + "} "
            + "float peak(float x,float c,float w) { return max(0.,1.-abs(x-c)/w); } "
            + "float beat(float x) { "
            + "    return -.11*peak(x,.22,.04)+.16*peak(x,.39,.04)-peak(x,.465,.05) "
            + "            +.6*peak(x,.54,.035)-.13*peak(x,.69,.08); "
            + "} "
            + "half4 main(float2 xy) { "
            + "    if (visibility <= 0.) return half4(0.); "
            + "    if (visibility >= 1.) return page.eval(xy); "
            + "    float t = visibility; "
            + "    float2 p = xy-.5*size; "
            + "    float unit = min(size.x,size.y); "
            + "    float k = unit/448.; "
            + "    float on = smoothstep(0.,.1,t)*(1.-smoothstep(.85,1.,t)); "
            + "    half3 tint = accent.rgb; "
            + "    half3 hot = mix(tint,half3(1.),half(.68)); ";
    private static final String SIGNATURE_END =
            "    half3 rgb = min(half3(1.),layer.rgb+light); "
            + "    return half4(rgb,max(layer.a,max(rgb.r,max(rgb.g,rgb.b)))); "
            + "} ";

    private static final String RESURRECTION_RIFT_MASK = SIGNATURE_START
            + "    float y = p.y/k; "
            + "    float openT = smoothstep(.14,1.,t); "
            + "    float tear = 55.*(jag(y/112.)-.5)+23.*(jag(y/32.)-.5) "
            + "            +8.*(jag(y/8.)-.5)+2.5*(jag(y/2.)-.5); "
            + "    float x = abs(p.x-(k*tear+.075*p.y)*(1.-openT)); "
            + "    float edge = (x-size.x*.83*openT*(1.-.30*pow(abs(p.y*2./size.y),1.8)))/k; "
            + "    float sweep = smoothstep(-6.,22.,(.59*size.y*smoothstep(0.,.34,t)-abs(p.y))/k); "
            + "    float d = abs(edge); "
            + "    if (edge > 154. || sweep <= 0.) return half4(0.); "
            + "    float cover = (1.-smoothstep(-1.,1.,edge))*sweep*smoothstep(.14,.20,t); "
            + "    float2 uv = p/(.91+.09*openT)+.5*size; "
            + "    half4 layer = half4(0.); if (cover != 0.) { layer = page.eval(clamp(uv,float2(.5),size-.5))*half(cover); } "
            + "    layer.rgb *= half(1.-.7*on*exp(-d/24.)); "
            + "    float spark = exp(-d/88.)*sparks(float2(x/k-t*255.,y+100.*t)/16.); "
            + "    half3 light = (tint*half(.8*exp(-d/28.)+.95*exp(-d/7.)) "
            + "            +hot*half(bell(d/2.8)+spark))*half(on*sweep); "
            + SIGNATURE_END;

    private static final String HEARTBEAT_SHOCKWAVE_MASK = SIGNATURE_START
            + "    float r = length(p); "
            + "    float s = (r-.55*length(size)*smoothstep(.19,1.,t))/k; "
            + "    float ripple = on*sin(s*.077)*bell(s/67.)*smoothstep(.16,.36,t); "
            + "    float2 uv = xy+p/max(r,.01)*k*(ripple*24.+12.*bell(s/17.)*on); "
            + "    float cover = (1.-smoothstep(-4.,3.,s))*smoothstep(.19,.26,t); "
            + "    half4 layer = half4(0.); if (cover != 0.) { layer = page.eval(clamp(uv,float2(.5),size-.5))*half(cover); } "
            + "    float ring = smoothstep(.20,.34,t)*on; "
            + "    float glow = .64*bell(s/34.)+bell((s+19.)/4.)+.45*bell((s-24.)/2.); "
            + "    float x = xy.x/size.x; "
            + "    float amp = 113.*(1.-smoothstep(.29,.59,t)); "
            + "    float dy = abs(p.y/k-amp*beat(x)); "
            + "    float slope = amp*(beat(x+.001)-beat(x-.001))*k/(.002*size.x); "
            + "    float d = dy/sqrt(1.+slope*slope); "
            + "    float head = smoothstep(0.,.32,t); "
            + "    float trace = smoothstep(.03,.1,x)*(1.-smoothstep(.9,.97,x)) "
            + "            *(1.-smoothstep(head,head+.014,x))*(1.-smoothstep(.29,.55,t)); "
            + "    float flash = bell((t-.245)/.065)*bell(r/(84.*k)); "
            + "    half3 light = tint*half(glow*ring+trace*1.3*exp(-max(d,dy*.34)/13.)+flash) "
            + "            +hot*half(ring*bell(s/2.8)+trace*bell(d/2.25)); "
            + SIGNATURE_END;

    private static final String PHOENIX_MASK = SIGNATURE_START
            + "    float x = abs(p.x)*2./size.x; "
            + "    float u = smoothstep(0.,1.,t); "
            + "    float y = (p.y+(u-.5)*size.y)/k-282.+534.*u; "
            + "    float z = y+150.*pow(x,1.65)+23.*sin(x*5.+t*5.)-44.; "
            + "    float edge = z+(jag(p.x/(18.*k)+t*3.)-.5)*36.+(jag(p.x/(53.*k)-t*2.)-.5)*48.; "
            + "    float2 uv = xy-float2(0.,.15*size.y*(1.-u)); "
            + "    half4 layer = page.eval(clamp(uv,float2(.5),size-.5))*half(smoothstep(-6.,10.,edge)); "
            + "    if (y > 260.) return layer; "
            + "    if (y < -520.) return half4(0.); "
            + "    half3 light = tint*half(1.12*bell(edge/58.)+1.3*bell(edge/15.))+hot*half(bell(edge/3.)); "
            + "    for (int i=0; i<8; ++i) { "
            + "        float j = float(i)/7.; "
            + "        float f = (x-.02-j*.05)/(.95-.81*j); "
            + "        if (f > 0. && f < 1.) { "
            + "            float arc = sin(3.14159*f); "
            + "            float spine = y-33.+j*12.+(340.-184.*j)*f*f-44.*arc; "
            + "            float width = 1.+(25.-11.*j)*pow(max(0.,arc),.76); "
            + "            float plume = smoothstep(0.,.18,f)*(1.-smoothstep(.94,1.,f)); "
            + "            float rib = .71+.29*cos(abs(spine)*.65-f*105.); "
            + "            float blade = 1.-smoothstep(.76,1.1,abs(spine)/width); "
            + "            half3 feather = tint*half(rib*blade*(.49+.51*f)+.35*bell(spine/width)); "
            + "            light += (feather+hot*half(bell(spine/2.3)))*half(plume); "
            + "        } "
            + "    } "
            + "    float dust = sparks((p/k+float2(19.*sin(y*.012+t*5.),1770.*u))/16.) "
            + "            +sparks((p/k+float2(0.,1330.*u))/29.); "
            + "    light = (light+hot*half(dust*bell((z+35.)/243.)))*half(on); "
            + SIGNATURE_END;

    private static final String RESURRECTION_MASK = SIGNATURE_START
            + "    float u = smoothstep(0.,1.,t); "
            + "    float2 q = xy/k; "
            + "    float phase = xy.x/size.x; "
            + "    float swirl = sin(phase*11.+t*6.+p.y/k*.006)*33.+23.*sin(phase*5.+t*9.); "
            + "    float y = (p.y+(u-.5)*size.y)/k+614.*(u-.5)+swirl; "
            + "    if (y > 370.) return page.eval(xy); "
            + "    if (y < -680.) return half4(0.); "
            + "    float n = fieldAt(q/65.)*130.+fieldAt(q/14.)*55.-90.; "
            + "    float edge = y+n+100.*(seedPair(floor(q/3.)).x-.5); "
            + "    float2 uv = xy+float2(30.*sin(y*.018+phase*12.),-75.)*k*bell(edge/85.); "
            + "    half4 layer = page.eval(clamp(uv,float2(.5),size-.5))*half(smoothstep(-6.,5.,edge)); "
            + "    float fire = .46*bell((y+n)/110.)+.54*bell((y+n)/62.)+bell(edge/20.); "
            + "    float dust = 0.; "
            + "    for (int i=0; i<4; ++i) { "
            + "        float j = float(i); "
            + "        float drift = sin(q.y*.009+3.*j+u*8.)*(18.+6.*j); "
            + "        float2 pos = q+float2(drift,u*(size.y/k+784.+j*138.)); "
            + "        float2 grid = (pos+79.*j)/(7.+5.*j); "
            + "        float2 rnd = seedPair(floor(grid)); "
            + "        float2 delta = fract(grid)-.15-.7*rnd; "
            + "        dust += smoothstep(.55,.99,rnd.x)*bell(length(delta*float2(1.,.95-.15*j))/.095); "
            + "    } "
            + "    dust *= bell((y+120.)/245.); "
            + "    half3 light = (tint*half(fire+1.8*dust)+hot*half(bell(edge/6.)+dust))*half(on); "
            + SIGNATURE_END;

    private static final String RR_ECLIPSE_MASK = SIGNATURE_START
            + "    float r = length(p)/k; "
            + "    float2 dir = p/max(length(p),.001); "
            + "    float extent = length(size)/k; "
            + "    float ring = 156.*smoothstep(0.,.32,t)+(.58*extent-156.)*smoothstep(.4,1.,t); "
            + "    float inner = .55*extent*smoothstep(.28,.99,t); "
            + "    float s = r-ring; "
            + "    float u = smoothstep(0.,1.,t); "
            + "    float2 uv = p/(.82+.18*u)+.5*size; "
            + "    half4 face = page.eval(clamp(uv,float2(.5),size-.5)); "
            + "    float cover = (1.-smoothstep(-2.,2.,r-inner))*smoothstep(.28,.34,t); "
            + "    if (r < inner-40. && cover >= 1.) return face; "
            + "    float n = fieldAt(dir*9.+s*.025+t*7.)*.52 "
            + "            +fieldAt(dir*32.+s*.032-t*4.)*.32+fieldAt(dir*85.+t*5.)*.16; "
            + "    float edge = s-12.*(n-.5); "
            + "    float disc = (1.-smoothstep(-2.,2.,edge))*smoothstep(0.,.08,t); "
            + "    half4 layer = mix(half4(0.,0.,0.,max(.56*on,disc)),face,half(cover)); "
            + "    float corona = exp(-abs(edge)/29.)*(.65+n)+bell(edge/6.) "
            + "            +smoothstep(.30,.83,n)*exp(-abs(s)/72.)*1.4; "
            + "    float angle = 5.*t-2.7; "
            + "    float flare = bell(length(dir-float2(cos(angle),sin(angle)))/.13)*bell(s/29.); "
            + "    half3 light = (tint*half(corona+flare)+hot*half(bell(edge/2.9)+flare)) "
            + "            *half(on*(1.-cover)); "
            + "    light += tint*half(on*bell((r-inner)/6.)*.7*smoothstep(.28,.44,t)); "
            + SIGNATURE_END;

    private static final String NEURAL_SURGE_MASK = SIGNATURE_START
            + "    float s = length(p)/k+100.-(.5*length(size)/k+274.)*t; "
            + "    if (s > 265.) return half4(0.); "
            + "    if (s < -510.) return page.eval(xy); "
            + "    float2 q = xy/k; "
            + "    float2 dir = p/max(length(p),.001); "
            + "    float2 d2 = float2(dir.x*dir.x-dir.y*dir.y,2.*dir.x*dir.y); "
            + "    float2 d4 = float2(d2.x*d2.x-d2.y*d2.y,2.*d2.x*d2.y); "
            + "    float2 d5 = float2(dot(d4,dir*float2(1.,-1.)),dot(d4,dir.yx)); "
            + "    float sin7 = dot(d5,d2.yx); "
            + "    float reveal = s+fieldAt(q/88.)*102.-50.; "
            + "    half4 layer = page.eval(xy)*half(1.-smoothstep(-16.,8.,reveal)); "
            + "    float glow = .36*bell(reveal/55.); "
            + "    float shine = 0.; "
            + "    for (int i=0; i<3; ++i) { "
            + "        float j = float(i); "
            + "        float wave = bell((s+60.+j*45.+65.*dot(d5,float2(sin(j),cos(j))))/130.); "
            + "        float spark = bell((s+100.+j*58.+35.*sin7)/26.); "
            + "        if (wave+spark > .01) { "
            + "            float spacing = 66.-14.*j; "
            + "            float2 z = (q+float2(83.*j,35.*j))/spacing; "
            + "            z += .65*float2(fieldAt(z*.91),fieldAt(z*.8+21.)); "
            + "            float2 f = fract(z), id = floor(z); "
            + "            float nearA = 9., nearB = 9.; "
            + "            for (int ix=0; ix<3; ++ix) { "
            + "                for (int iy=0; iy<3; ++iy) { "
            + "                    float2 cell = float2(float(ix),float(iy))-1.; "
            + "                    float2 v = cell+.12+.76*seedPair(cell+id)-f; "
            + "                    float d = dot(v,v); "
            + "                    nearB = min(nearB,max(nearA,d)); "
            + "                    nearA = min(nearA,d); "
            + "                } "
            + "            } "
            + "            float path = (sqrt(nearB)-sqrt(nearA))*spacing; "
            + "            float node = bell(sqrt(nearA)*spacing/3.); "
            + "            glow += .74*wave*(.58*exp(-path/5.)+1.2*bell(path/1.6)+node); "
            + "            shine += .56*wave*bell(path/.85)+1.1*spark*bell(path/2.7); "
            + "        } "
            + "    } "
            + "    half3 light = (tint*half(glow)+hot*half(shine))*half(on); "
            + SIGNATURE_END;

    private static final String FLATLINE_MASK = SIGNATURE_START
            + "    float h = 3.*k+(.5*size.y-3.*k)*smoothstep(.42,1.,t); "
            + "    float width = .5*size.x*smoothstep(0.,.19,t); "
            + "    float m = xy.x/size.x-1.13+1.25*smoothstep(.055,.49,t); "
            + "    float amp = 103.*k*smoothstep(.03,.18,t)*(1.-smoothstep(.36,.55,t)); "
            + "    float pulse = -.17*bell((m+.107)/.026)+.18*bell((m+.044)/.013) "
            + "            -bell(m/.024)+.64*bell((m-.049)/.019)-.16*bell((m-.137)/.044); "
            + "    float y = p.y-amp*pulse; "
            + "    float edge = (abs(y)-h)/k; "
            + "    float2 uv = float2(xy.x,size.y*(.5+.5*y/h)); "
            + "    half4 layer = page.eval(uv)*half(smoothstep(.39,.58,t)*(1.-smoothstep(-1.,0.,edge))); "
            + "    float line = abs(edge+3.); "
            + "    float gain = on*(1.-smoothstep(-2.,3.,(abs(p.x)-width)/k))*(1.-smoothstep(.54,.91,t)); "
            + "    float halo = gain*(1.32*exp(-line/13.)+.39*exp(-line/43.)+.45*bell(m/.11)*bell(y/(65.*k))); "
            + "    half3 light = tint*half(halo+bell((t-.455)/.055)*bell(y/(24.*k))) "
            + "            +hot*half(gain*bell(line/2.6)); "
            + SIGNATURE_END;

    private static final String QUANTUM_STITCH_MASK = SIGNATURE_START
            + "    float pitch = max(3.,11.*k); "
            + "    float row = floor(xy.y/pitch); "
            + "    float dir = fract(row*.5)<.25 ? 1. : -1.; "
            + "    float arrival = .09+.24*grain(row+3.)+.46*abs(p.y/size.y); "
            + "    float prog = smoothstep(arrival-.08,arrival+.45,t); "
            + "    float d = (p.x*dir-(prog-.5)*1.5*size.x)/k; "
            + "    float u = xy.x/size.x; "
            + "    float slack = sin(u*3.141593)*sin(u*6.+t*8.+row)*3.*bell(d/96.); "
            + "    float fiber = (fract(xy.y/pitch)-.5)*11.+slack; "
            + "    float h = 5.5*smoothstep(-8.,85.,-d); "
            + "    float fill = 1.-smoothstep(h-.5,h+.5,abs(fiber)); "
            + "    float cover = (1.-smoothstep(-1.,1.,d))*mix(fill,1.,smoothstep(.87,1.,t)); "
            + "    half4 layer = half4(0.); if (cover != 0.) { layer = page.eval(xy+float2(dir*min(d,0.)*.157*k*bell(d/60.),0.))*half(cover); } "
            + "    float tail = exp(-abs(d)/84.)*(1.-smoothstep(0.,5.,d)); "
            + "    float glow = tail*(.38*bell(fiber/5.)+1.5*bell(fiber/1.25)); "
            + "    float knot = bell(d/6.)*bell(fiber/2.8); "
            + "    float dust = sparks((xy/k+float2(210.*t,0.))/6.)*bell((d+16.)/54.); "
            + "    half3 light = tint*half(on*(glow+.42*bell(d/29.)+.65*dust)) "
            + "            +hot*half(on*(knot+tail*bell(fiber/.68))); "
            + SIGNATURE_END;

    private static final String RR_OVERDRIVE_MASK = SIGNATURE_START
            + "    float v = smoothstep(0.,1.,t); "
            + "    float zoom = .09+.91*(1.-pow(max(0.,1.-v),1.65))+.075*bell((t-.72)/.12); "
            + "    float wave = sin(t*3.141593); "
            + "    float kick = wave*wave; "
            + "    half4 layer = half4(0.); "
            + "    float rim = 0.; "
            + "    for (int i=5;i>=0;--i) { "
            + "        float j = float(i); "
            + "        float2 loc = p/(zoom*(1.+j*kick*.134)); "
            + "        float2 edge = (abs(loc)-.5*size)/k; "
            + "        float d = max(edge.x,edge.y); "
            + "        float2 uv = loc+.5*size; "
            + "        half4 col = page.eval(uv); "
            + "        float strength = 1.; "
            + "        if (i==0) { "
            + "            float2 off = .016*kick*loc; "
            + "            col.r = min(col.a,page.eval(uv+off).r); "
            + "            col.b = min(col.a,page.eval(uv-off).b); "
            + "        } else { "
            + "            strength = .21/(1.+j*.12); "
            + "            col.rgb = min(half3(col.a),col.rgb*tint*2.4); "
            + "        } "
            + "        float mask = (1.-smoothstep(-1.,0.,d))*smoothstep(0.,.27,t); "
            + "        layer = mix(layer,col,half(mask*strength)); "
            + "        rim += .54*bell(d/4.)/(j+1.); "
            + "    } "
            + "    float a = sign(p.y)*acos(clamp(p.x/max(length(p),.001),-1.,1.)); "
            + "    float r = length(p)/k; "
            + "    float2 q = abs(p/size); "
            + "    float streak = pow(grain(floor(a*207.)),9.)*bell((r-300.-135.*sin(a*13.+t*8.))/117.); "
            + "    float flash = .6*bell((t-.67)/.05)*bell((r-265.)/115.); "
            + "    half3 light = tint*half(kick*rim+flash) "
            + "            +(tint+.25)*half(kick*streak*smoothstep(.24,.58,max(q.x,q.y))); "
            + SIGNATURE_END;

    private static final String SINGULARITY_MASK = SIGNATURE_START
            + "    float mass = smoothstep(0.,.42,t)*(1.-smoothstep(.57,.99,t)); "
            + "    float iris = .55*length(size)*smoothstep(.42,1.,t)/k; "
            + "    float radius = 107.*mass+iris; "
            + "    float r = length(p)/k; "
            + "    float d = r-radius; "
            + "    float angle = mass*(1.5+4.*t)*exp(-abs(d)/99.); "
            + "    float2 spin = cos(angle)*p+sin(angle)*float2(-p.y,p.x); "
            + "    float rot = -.33+.28*sin(t*4.); "
            + "    float2 z = (cos(rot)*p+sin(rot)*float2(-p.y,p.x))/k; "
            + "    z.y += .00057*z.x*z.x*mass; "
            + "    float path = length(z*float2(1.,4.))-1.54*radius; "
            + "    float phi = sign(z.y)*acos(clamp(z.x/max(length(z*float2(1.,4.)),.001),-1.,1.)); "
            + "    float lanes = .56+.29*sin(path*1.23+3.*phi+22.*t)+.15*cos(path*.65+6.*phi-15.*t); "
            + "    float visible = max(smoothstep(-1.,3.,d),smoothstep(-5.,6.,z.y)); "
            + "    float disk = exp(-abs(path)/38.)*lanes*mass*visible*(.87+.47*cos(phi-13.*t)); "
            + "    float lens = mass*(exp(-abs(d)/25.)+.64*bell(d/5.)); "
            + "    float dust = mass*sparks((spin/k+448.)/19.)*smoothstep(3.,45.,d); "
            + "    float reveal = (1.-smoothstep(-3.,2.,r-iris))*smoothstep(.42,.54,t); "
            + "    half4 layer = half4(0.,0.,0.,max(.72*mass,1.-smoothstep(-1.,1.,d))); "
            + "    layer = mix(layer,page.eval(.5*size+spin*(1.+.54*mass)),half(reveal)); "
            + "    float glow = lens+2.55*disk+dust; "
            + "    float shine = .55*bell(d/2.)*mass+disk*bell(path/10.)+mass*bell(path/3.)*visible; "
            + "    half3 light = (tint*half(glow)+hot*half(shine))*half(1.-reveal) "
            + "            +tint*half(on*bell((r-iris)/10.)*smoothstep(.39,.51,t)); "
            + SIGNATURE_END;

    // One lazily rasterized alpha texture for the unicorn effects. All color
    // comes from the per-transition uniform, including after a preset change.
    private static final class UnicornCrest {
        static final android.graphics.BitmapShader SHADER = create();

        private static android.graphics.BitmapShader create() {
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
                    384, 384, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
            canvas.translate(192f, 212f);
            android.graphics.Path head = android.util.PathParser.createPathFromPathData(
                    "M-134 125 Q-109 86 -118 31 Q-146 45 -172 37 Q-114 11 -104 -22 "
                    + "Q-145 -5 -177 -22 Q-119 -32 -82 -69 Q-122 -60 -146 -77 "
                    + "Q-65 -76 -36 -103 L-46 -145 L-4 -112 Q25 -116 46 -93 "
                    + "L157 -165 L69 -65 Q74 -42 122 1 Q133 12 112 35 L98 41 "
                    + "Q85 42 79 26 L20 1 Q-22 14 -12 51 Q-6 90 46 116 Q-51 81 -134 125Z");
            android.graphics.Paint pen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            pen.setAlpha(52);
            canvas.drawPath(head, pen);
            pen.setStyle(android.graphics.Paint.Style.STROKE);
            pen.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            pen.setStrokeWidth(13f);
            canvas.drawPath(head, pen);
            pen.setAlpha(255);
            pen.setStrokeWidth(4f);
            canvas.drawPath(head, pen);
            canvas.drawPath(android.util.PathParser.createPathFromPathData(
                    "M19 -60 Q45 -57 50 -42 Q30 -42 19 -60 M-110 89 Q-78 -19 -25 -54 "
                    + "M-99 -23 Q-34 -95 3 -86 M-70 88 Q-63 37 -26 14 M-3 -20 Q-54 -19 -27 24 "
                    + "M91 10 L102 14 M55 -80L78 -89 M83 -105 L92 -103"), pen);
            android.graphics.Shader.TileMode mode = android.graphics.Shader.TileMode.CLAMP;
            android.graphics.BitmapShader shader = new android.graphics.BitmapShader(bitmap, mode, mode);
            shader.setFilterMode(android.graphics.BitmapShader.FILTER_MODE_LINEAR);
            return shader;
        }
    }

    private static final String UNICORN_RUSH_MASK = "uniform shader crest; " + SIGNATURE_START
            + "float u = t*t*(3.-2.*t); "
            + "float front = 1.05*u*(2.-u)-.05; "
            + "float2 uv = xy/size; "
            + "float2 src = uv+float2(1.-front,0.); "
            + "float edge = (src.x-1.)*size.x/k; "
            + "half4 layer = page.eval(clamp(src,0.,1.)*size)*half(1.-smoothstep(0.,2.,edge)); "
            + "float2 h = (p-float2((1.86*u-.93)*size.x,.045*unit*sin(6.283*u)))/unit; "
            + "float mark = crest.eval(h*535.+float2(192.,212.)).a; "
            + "float wake = smoothstep(.03,.28,-h.x)*(1.-smoothstep(.3,1.35,-h.x)); "
            + "float y = h.y+.043*sin(10.*h.x+12.*t)+.021*sin(24.*h.x+16.*t); "
            + "float streak = wake*bell(y/.21)*(.25+.75*bell(sin(89.*y+5.*t)/.28)); "
            + "float rim = bell(edge/6.)+.38*bell(edge/27.); "
            + "layer *= half(1.-.8*on*smoothstep(.01,.15,mark)); "
            + "half3 light = half(on)*(tint*half(.8*streak+mark+.52*rim) "
            + "        +hot*half(smoothstep(.72,1.,mark)+.4*rim)); "
            + SIGNATURE_END;

    private static final String HORN_SPLIT_MASK = SIGNATURE_START
            + "float2 axis = float2(.83,-.55776); "
            + "float2 normal = float2(-axis.y,axis.x); "
            + "float dist = dot(p,normal); "
            + "float gap = .51*dot(size,normal)*(1.-t)*(1.-t); "
            + "float2 src = xy-normal*sign(dist)*gap; "
            + "float seam = (abs(dist)-gap)/k; "
            + "float2 bound = min(src,size-src); "
            + "float coverage = smoothstep(-1.,1.,seam)*smoothstep(-1.,0.,min(bound.x,bound.y)/k); "
            + "half4 layer = page.eval(clamp(src,float2(0.),size))*half(coverage); "
            + "float lead = (1.65*t-.49)*unit; "
            + "float x = (lead-dot(p,axis))/unit; "
            + "float radius = max(.001,x*.104); "
            + "float y = dist/unit; "
            + "float horn = smoothstep(0.,.012,x)*(1.-smoothstep(.65,.74,x)); "
            + "float facet = fract(x*12.+y*5.); "
            + "float inside = horn*(1.-smoothstep(radius,radius+.004,abs(y))); "
            + "float core = inside*(.2+.8*bell(y/(radius*.5))+.65*bell(facet/.1)); "
            + "float glint = horn*(bell((abs(y)-radius)/.005)+.34*bell(y/.074)); "
            + "float2 chip = (p/k-normal*sign(dist)*gap/k*.65)/21.; "
            + "float2 seed = seedPair(floor(chip)); "
            + "float2 fragment = abs(fract(chip)-.5); "
            + "float shard = 1.-smoothstep(.13,.2,fragment.x+fragment.y*.53); "
            + "float shards = shard*smoothstep(.74,.95,seed.x)*bell(seam/89.); "
            + "half3 light = half(on)*(tint*half(inside+.55*glint+bell(seam/9.)+shards) "
            + "        +hot*half(core+.64*glint+.5*bell(seam/2.))); "
            + SIGNATURE_END;

    private static final String KANGBOW_MASK = SIGNATURE_START
            + "float u = t*(2.-t); "
            + "float lift = .23*unit*sin(6.28318*u); "
            + "float2 center = float2((1.2*u-.7)*size.x,.5*size.y+lift); "
            + "float zoom = .29+.71*u; "
            + "float2 src = (xy-center)/zoom+.5*size; "
            + "float2 bound = min(src,size-src); "
            + "float inside = smoothstep(-1.,0.,min(bound.x,bound.y)/k); "
            + "half4 layer = page.eval(clamp(src,float2(0.),size))*half(inside); "
            + "float phase = (xy.x/size.x+.7)/1.2; "
            + "float y = (p.y-.23*unit*sin(6.28318*phase))/unit; "
            + "float band = (y+.12)*25.; "
            + "float width = 1.-smoothstep(.111,.12,abs(y)); "
            + "float stripe = width*(.27+.11*floor(band))*(.52+.48*smoothstep(.0,.13,fract(band))); "
            + "float tail = 1.-smoothstep(.37,.86,abs(u-phase)); "
            + "float stars = sparks((p/k+float2(-155.*u,0.))/32.); "
            + "float shine = bell((abs(y)-.113)/.004)+stars*bell(y/.32); "
            + "half3 light = half(on*tail*(1.-inside))*(tint*half(stripe+.46*bell(y/.17)) "
            + "        +hot*half(.65*shine+.16*stripe)); "
            + SIGNATURE_END;

    private static final String UNICORN_DUST_MASK = "uniform shader crest; " + SIGNATURE_START
            + "float2 cell = floor(p/(8.*k)); "
            + "float2 r = seedPair(cell); "
            + "float front = 1.42*t-.2; "
            + "float edge = front-xy.x/size.x; "
            + "float cover = smoothstep(-.03,.03,edge+.26*(r.x-.5)); "
            + "half4 layer = half4(0.); if (cover != 0.) { layer = page.eval(xy)*half(cover); } "
            + "float2 center = float2((.14+.22*t)*size.x,-.035*unit); "
            + "float2 q = (p-center)/unit; "
            + "float2 block = (cell+.5)*8./448.-center/unit; "
            + "float gather = smoothstep(.12,.61,t); "
            + "float2 drift = block+gather*(r-.5)*.48; "
            + "float mark = crest.eval(drift*500.+float2(192.,212.)).a; "
            + "float outline = crest.eval(q*500.+float2(192.,212.)).a; "
            + "float2 local = abs(fract(p/(8.*k))-.5); "
            + "float square = 1.-smoothstep(.23,.39,max(local.x,local.y)); "
            + "float dust = square*(.28+.72*r.y)*(mark*2.6+bell(edge/.13)); "
            + "float shine = outline*(1.-gather)*smoothstep(.35,.78,outline); "
            + "float halo = bell(edge/.085)*(.3+.7*r.x); "
            + "half3 light = half(on)*(tint*half(dust+halo+.42*outline*(1.-gather)) "
            + "        +hot*half(.8*shine+.38*dust)); "
            + SIGNATURE_END;

    private static final String UNICORN_GATE_MASK = "uniform shader crest; " + SIGNATURE_START
            + "float u = t*t*(3.-2.*t); "
            + "float gap = .56*size.x*(1.-u)*(1.-u); "
            + "float x = abs(p.x)-gap; "
            + "float side = p.x < 0. ? -1. : 1.; "
            + "float2 src = float2(.5*size.x+side*x,xy.y); "
            + "half4 layer = page.eval(src)*half(smoothstep(-1.,0.,x)); "
            + "float2 uv = float2(.23-x/unit,p.y/unit); "
            + "float crestAlpha = crest.eval(uv*796.+float2(192.,212.)).a; "
            + "float seam = bell(x/(5.*k))+.28*bell(x/(21.*k)); "
            + "float stars = sparks((p/k+float2(0.,t*112.))/21.)*(1.-smoothstep(-6.,2.,x/k)); "
            + "layer *= half(1.-on*.8*smoothstep(.04,.2,crestAlpha)); "
            + "half3 light = half(on)*(tint*half(seam+crestAlpha+stars) "
            + "        +hot*half(.5*seam+stars+smoothstep(.62,.98,crestAlpha))); "
            + SIGNATURE_END;

    private static final String MANE_WAVE_MASK = "uniform shader crest; " + SIGNATURE_START
            + "float u = t*t*(3.-2.*t); "
            + "float x = p.x/unit; "
            + "float center = .5*size.y+(.5-u)*(size.y+.52*unit); "
            + "float wave = .114*sin(6.4*x+5.*u)+.033*sin(11.*x+2.*u); "
            + "float d = (xy.y-center)/unit-wave; "
            + "half4 layer = page.eval(xy)*half(smoothstep(-.004,.004,d)); "
            + "float lane = d/(.017+.008*cos(6.4*x+5.*u)); "
            + "float hair = bell((fract(lane+.5)-.5)/.135)*(1.-smoothstep(5.8,6.3,abs(lane))); "
            + "float cx = (u-.5)*1.45*size.x/unit; "
            + "float cy = .114*sin(6.4*cx+5.*u)+.033*sin(11.*cx+2.*u)-.072; "
            + "float2 uv = float2(x-cx,(xy.y-center)/unit-cy); "
            + "float mark = crest.eval(uv*1180.+float2(192.,212.)).a; "
            + "layer *= half(1.-.75*on*smoothstep(.04,.2,mark)); "
            + "half3 light = half(on)*(tint*half(.84*hair+.28*bell(d/.08)+mark) "
            + "        +hot*half(.78*bell(d/.006)+smoothstep(.58,.98,mark))); "
            + SIGNATURE_END;

    private static final String STARDUST_SPIRAL_MASK = SIGNATURE_START
            + "float u = t*t*(3.-2.*t); "
            + "float r = length(p); "
            + "float radius = .5*length(size); "
            + "float d = (r-u*radius)/k; "
            + "half4 layer = page.eval(xy)*half(1.-smoothstep(-1.,1.,d)); "
            + "float a = 10.99557*r/radius; "
            + "float spoke = dot(p,float2(cos(a),sin(a)))/max(r,.001); "
            + "float trail = (1.-smoothstep(0.,6.,d))*smoothstep(-.66*radius,0.,d*k); "
            + "float swirl = bell((1.-spoke)*150.)*trail; "
            + "float dust = sparks((p/k+75.)/16.)*smoothstep(.76,1.,spoke)*trail; "
            + "float2 tip = abs(p-u*radius*float2(cos(10.99557*u),sin(10.99557*u)))/k; "
            + "float star = bell((tip.x*tip.y)/69.)*bell(length(tip)/35.); "
            + "half3 light = half(on)*(tint*half(swirl+.4*bell(d/6.)+dust+star) "
            + "        +hot*half(star+.7*dust+.5*swirl)); "
            + SIGNATURE_END;

    private static final String KANG_CROWN_MASK = "uniform shader crest; " + SIGNATURE_START
            + "float u = t*t*(3.-2.*t); "
            + "float bounce = sin(3.141593*u); "
            + "float drop = -size.y*(1.-u)*(1.-u)+.14*unit*bounce*bounce; "
            + "float2 zoom = float2(.54+.46*u)+float2(.21,-.19)*bounce; "
            + "float2 src = (p-float2(0.,drop))/zoom+.5*size; "
            + "float2 bound = min(src,size-src); "
            + "half4 layer = page.eval(clamp(src,float2(0.),size))*half(smoothstep(-1.,0.,min(bound.x,bound.y))); "
            + "float2 v = (p-float2(0.,.5*drop+.19*unit-.25*size.y))/unit; "
            + "v.y += .18; "
            + "float x = abs(v.x); "
            + "float top = x < .16 ? -.2+1.2*x : -.008-.57*(x-.16); "
            + "float edge = max(max(top-v.y,v.y-.108),x-.335+.34*v.y); "
            + "float crown = 1.-smoothstep(0.,.006,edge); "
            + "float mark = crest.eval(v*2180.+float2(192.,212.)).a; "
            + "float ring = bell((length(float2(p.x,9.*(p.y-.43*size.y)))/unit-.46*bounce)/.017); "
            + "float rim = bell(edge/.009)+bell((v.y-.07)/.007)*crown; "
            + "layer *= half(1.-.9*on*crown); "
            + "half3 light = half(on)*(tint*half(.78*crown+ring+rim)+hot*half(rim+mark)); "
            + SIGNATURE_END;

    private static final String SLIM_PIE_MASK = SIGNATURE_START
            + "float2 v = float2(p.x,xy.y-size.y); "
            + "float r = length(v); "
            + "float a = acos(clamp(-v.x/max(r,.001),-1.,1.)); "
            + "float u = t*t*(3.-2.*t); "
            + "float d = (3.141593*u-a)*r/k; "
            + "half4 layer = page.eval(xy)*half(smoothstep(-1.,1.,d)); "
            + "float segment = a*1.591549; "
            + "float wedge = smoothstep(.015,.065,min(fract(segment),1.-fract(segment))); "
            + "float arc = (1.-smoothstep(.039,.045,abs(r/unit-.35)))*wedge; "
            + "float ring = bell((r/unit-.42)/.006)*smoothstep(-1.,1.,d); "
            + "float activeSlice = abs(floor(segment)-floor(5.*u)) < .5 ? 1. : 0.; "
            + "half3 light = half(on)*(tint*half(.72*arc+ring+.46*bell(d/8.)) "
            + "        +hot*half(.74*arc*activeSlice+bell(d/1.8))); "
            + SIGNATURE_END;

    private static final String SIDEBAR_STACK_MASK = SIGNATURE_START
            + "float u = t*t*(3.-2.*t); "
            + "float b = sin(3.141593*u); "
            + "float zoom = .19+.81*u; "
            + "float2 src = (p-float2(size.x*(.72*(1.-u)*(1.-u)+.19*b),0.))/zoom+.5*size; "
            + "float2 bounds = min(src,size-src); "
            + "float d = min(bounds.x,bounds.y)/k; "
            + "float cover = smoothstep(-1.,0.,d); "
            + "float2 rail = float2(xy.x/size.x-.88-.33*(1.-u)*(1.-u),p.y/size.y); "
            + "float row = floor(rail.y*5.+.5); "
            + "float2 card = float2(rail.x,rail.y-row*.2)/float2(.142,.166)+.5; "
            + "float2 border = min(card,1.-card); "
            + "float inset = min(border.x,border.y); "
            + "float stack = on*min(1.,abs(row))*smoothstep(0.,.02,inset)*(1.-cover); "
            + "half4 layer = half4(0.); if (cover != 0.) { layer = page.eval(clamp(src,float2(0.),size))*half(cover); } "
            + "layer += page.eval(clamp(card,0.,1.)*size)*half(.65*stack); "
            + "half3 light = tint*half(.7*on*bell(d/4.)+.26*stack) "
            + "        +hot*half(stack*bell(inset/.04)); "
            + SIGNATURE_END;

    private static final String REAL_DARK_MASK = SIGNATURE_START
            + "float y = (xy.y-(1.-t)*size.y)/k; "
            + "float cover = smoothstep(-1.,1.,y); "
            + "half4 layer = mix(half4(0.,0.,0.,.92*on),page.eval(xy),half(cover)); "
            + "float glow = .56*bell(y/19.)+.32*bell(y/48.)*(1.-cover); "
            + "half3 light = half(on)*(tint*half(glow)+hot*half(bell(y/2.))); "
            + SIGNATURE_END;

    private static final String SLIM_RIBBON_MASK = SIGNATURE_START
            + "float band = xy.y*12./size.y; "
            + "float row = min(11.,floor(band)); "
            + "float u = smoothstep(0.,1.,t*1.65-.058*row); "
            + "float side = 4.*fract(.5*row)-1.; "
            + "float x = xy.x-side*size.x*(1.-u)*(1.-u); "
            + "float d = min(x,size.x-x)/k; "
            + "float cover = smoothstep(-1.,0.,d)*smoothstep(0.,.02,u); "
            + "half4 layer = half4(0.); if (cover != 0.) { layer = page.eval(float2(clamp(x,0.,size.x),xy.y))*half(cover); } "
            + "float rim = bell(fract(band)*size.y/(24.*k))*cover; "
            + "float shine = sin(3.141593*u)*on; "
            + "half3 light = half(shine)*(tint*half(.5*rim+.55*bell(d/9.)) "
            + "        +hot*half(.65*rim+bell(d/2.))); "
            + SIGNATURE_END;

    public static RuntimeShader signatureMask(int style, int accent) {
        final String source;
        switch (style) {
            case PULSE_COLLAPSE: return pulseCollapseMask(accent);
            case RESURRECTION_RIFT: source = RESURRECTION_RIFT_MASK; break;
            case HEARTBEAT_SHOCKWAVE: source = HEARTBEAT_SHOCKWAVE_MASK; break;
            case PHOENIX: source = PHOENIX_MASK; break;
            case RESURRECTION: source = RESURRECTION_MASK; break;
            case RR_ECLIPSE: source = RR_ECLIPSE_MASK; break;
            case NEURAL_SURGE: source = NEURAL_SURGE_MASK; break;
            case FLATLINE: source = FLATLINE_MASK; break;
            case QUANTUM_STITCH: source = QUANTUM_STITCH_MASK; break;
            case RR_OVERDRIVE: source = RR_OVERDRIVE_MASK; break;
            case SINGULARITY: source = SINGULARITY_MASK; break;
            case UNICORN_RUSH: source = UNICORN_RUSH_MASK; break;
            case HORN_SPLIT: source = HORN_SPLIT_MASK; break;
            case KANGBOW: source = KANGBOW_MASK; break;
            case UNICORN_DUST: source = UNICORN_DUST_MASK; break;
            case UNICORN_GATE: source = UNICORN_GATE_MASK; break;
            case MANE_WAVE: source = MANE_WAVE_MASK; break;
            case STARDUST_SPIRAL: source = STARDUST_SPIRAL_MASK; break;
            case KANG_CROWN: source = KANG_CROWN_MASK; break;
            case SLIM_PIE: source = SLIM_PIE_MASK; break;
            case SIDEBAR_STACK: source = SIDEBAR_STACK_MASK; break;
            case REAL_DARK: source = REAL_DARK_MASK; break;
            case SLIM_RIBBON: source = SLIM_RIBBON_MASK; break;
            default: throw new IllegalArgumentException("Unknown signature style " + style);
        }
        RuntimeShader mask = new RuntimeShader(source);
        if (style == UNICORN_RUSH || style == UNICORN_DUST || style == UNICORN_GATE
                || style == MANE_WAVE || style == KANG_CROWN) {
            mask.setInputShader("crest", UnicornCrest.SHADER);
        }
        mask.setColorUniform("accent", accent);
        return mask;
    }

    /** Sweep one heartbeat, then separate its edges. Exit retraces the same frames. */
    public static RuntimeShader pulseCollapseMask(int accent) {
        RuntimeShader mask = new RuntimeShader(
                "uniform shader page; "
                + "uniform float2 size; "
                + "uniform float visibility; "
                + "layout(color) uniform half4 accent; "
                + "float peak(float x, float center, float width) { "
                + "    return max(0., 1.-abs(x-center)/width); "
                + "} "
                + "float beat(float x) { "
                + "    return -.11*peak(x,.22,.04)+.16*peak(x,.39,.04) "
                + "            -peak(x,.465,.045)+.60*peak(x,.535,.035) "
                + "            -.12*peak(x,.605,.035)-.14*peak(x,.71,.07); "
                + "} "
                + "half4 main(float2 xy) { "
                + "    if (visibility <= 0.) return half4(0.); "
                + "    if (visibility >= 1.) return page.eval(xy); "
                + "    float t = visibility; "
                + "    float unit = min(size.x,size.y); "
                + "    float spread = smoothstep(.32,1.,t); "
                + "    float2 p = xy-.5*size; "
                + "    float edge = abs(p.y)-.5*size.y*spread; "
                + "    float inset = .045*unit*(1.-spread); "
                + "    float side = abs(p.x)-.5*size.x+inset; "
                + "    float radius = min(inset,.5*size.y*spread); "
                + "    float2 q = float2(side,edge)+radius; "
                + "    float d = min(max(q.x,q.y),0.)+length(max(q,0.))-radius; "
                + "    float cover = (1.-smoothstep(-1.,1.,d))*smoothstep(.32,.38,t); "
                + "    half4 src = page.eval(xy); "
                + "    half4 layer = src*half(cover); "
                + "    if (t >= .88) return layer; "
                + "    float span = size.x-2.*inset; "
                + "    float x = (xy.x-inset)/span; "
                + "    float head = smoothstep(0.,.48,t); "
                + "    float amp = .245*unit*(1.-smoothstep(.44,.82,t)); "
                + "    float y = amp*beat(x); "
                + "    float stroke = max(1.,unit*.004); "
                + "    float slope = amp*(beat(x+.001)-beat(x-.001))/(.002*span); "
                + "    float dist = abs(abs(p.y-y)-.5*size.y*spread); "
                + "    float u = dist/(stroke*sqrt(1.+slope*slope)); "
                + "    float sweep = smoothstep(-.008,.008,x)*(1.-smoothstep(head,head+.008,x)); "
                + "    if (t < .48) layer *= half(1.-smoothstep(head,head+.008,x)); "
                + "    float fade = smoothstep(0.,.06,t)*(1.-smoothstep(.60,.88,t)); "
                + "    float rim = (1.-smoothstep(.45,1.4,u))*sweep; "
                + "    float halo = exp(-.38*max(u,dist/(2.*stroke)))*sweep; "
                + "    float spark = 0.; "
                + "    if (sweep > 0. && abs(edge) < .24*unit) { "
                + "        float2 grid = float2(p.x,edge)*22./unit; "
                + "        float3 seed = fract(floor(grid).xyx*.1031); "
                + "        seed += dot(seed,seed.yzx+33.33); "
                + "        float id = fract((seed.x+seed.y)*seed.z); "
                + "        float r = length(fract(grid)-.5); "
                + "        spark = smoothstep(.78,1.,id)*(1.-smoothstep(.025,.13,r))*sweep; "
                + "    } "
                + "    half3 color = accent.rgb; "
                + "    half3 light = (color*half(halo+.7*rim+spark)+half3(.78*rim+.4*spark))*half(fade); "
                + "    half3 rgb = min(half3(1.),layer.rgb+light); "
                + "    return half4(rgb,max(layer.a,max(rgb.r,max(rgb.g,rgb.b)))); "
                + "} ");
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
        applyViewProgress(view, style, p, enter, slidePx, false);
    }

    private static void applyViewProgress(View view, int style, float p, boolean enter,
            float slidePx, boolean toast) {
        p = Math.max(0f, Math.min(1f, p));
        float hidden = 1f - p;
        view.setAlpha(p);
        view.setTranslationX(0f);
        view.setTranslationY(style == SLIDE ? slidePx * hidden : 0f);
        float rotation = style == ROTATION ? (enter ? -28f : 28f) * hidden : 0f;
        float scale = 1f;
        if (style == ZOOM || style == DEFAULT) scale = 1f - 0.16f * hidden;
        if (style == BOUNCE) {
            scale = 1f - 0.22f * hidden;
            if (enter) scale = 0.78f + 0.22f
                    * BOUNCE_INTERPOLATOR.getInterpolation(p);
        }
        // Resolve fitted toast geometry before writing properties, avoiding a second
        // transform and invalidation for rotation, slide and overshooting bounce.
        if (toast && view.getWidth() > 0 && view.getHeight() > 0) {
            if (style == ROTATION) {
                float aspect = (float) view.getHeight() / view.getWidth();
                float degrees = Math.min(28f, (float) Math.toDegrees(Math.atan(aspect)) * .6f);
                rotation = (enter ? -degrees : degrees) * hidden;
                double angle = Math.toRadians(Math.abs(rotation));
                scale = (float) (1.0 / (Math.cos(angle)
                        + Math.max(aspect, 1f / aspect) * Math.sin(angle)));
            } else if (style == BOUNCE) {
                scale = Math.min(1f, scale);
            }
        } else {
            toast = false;
        }
        view.setRotation(rotation);
        view.setScaleX(style == FLIP ? 1f - 0.88f * hidden : scale);
        view.setScaleY(toast && style == SLIDE ? 1f - .48f * hidden : scale);
    }

    /** Fracture and Pixel Dissolve reveal the destination by breaking apart the old page. */
    public static boolean destroysOutgoingWindow(int style) {
        return style == FRACTURE || style == PIXEL_DISSOLVE;
    }

    public static boolean isSurfaceStyle(int style) {
        return style >= PIXEL_DISSOLVE && style <= SLIM_RIBBON;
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

    /**
     * Keep only idle builders. Each animation checks out its own mutable uniforms, even
     * when two windows use the same effect. Compiling and setting uniforms never holds
     * the lock. Views and Shell use separate pools so captured inputs cannot cross paths.
     */
    public static final class MaskPool {
        private final android.util.LruCache<Integer, RuntimeShader> mIdle =
                new android.util.LruCache<>(2);

        public RuntimeShader acquire(int style, int accent) {
            RuntimeShader shader = mIdle.remove(style);
            if (shader == null) return createMask(style, accent);
            if (style >= GRAVITY_WELL) shader.setColorUniform("accent", accent);
            return shader;
        }

        private void recycle(int style, RuntimeShader shader) {
            mIdle.put(style, shader);
        }

        // RuntimeShader retains input shaders in both its Java map and native builder.
        // Replace the captured BitmapShader before allowing the builder into the pool.
        public void recycleWindow(int style, RuntimeShader shader) {
            try {
                shader.setInputShader("page", EmptyInput.SHADER);
                recycle(style, shader);
            } catch (RuntimeException ignored) {
                // Discard the builder if it cannot be detached. Never delay Shell cleanup.
            }
        }

        private static final class EmptyInput {
            static final android.graphics.Shader SHADER = new android.graphics.LinearGradient(
                    0f, 0f, 1f, 0f, 0, 0, android.graphics.Shader.TileMode.CLAMP);
        }
    }

    // Read only the latest callback and a monotonic clock. No animation polls a sensor.
    static final class ThermalHistory {
        private long mHotSince = -1;
        private int mStatus;

        synchronized void record(long now, int status) {
            mStatus = status;
            if (status < android.os.PowerManager.THERMAL_STATUS_MODERATE) {
                mHotSince = -1;
            } else if (mHotSince < 0) {
                mHotSince = now;
            }
        }

        synchronized int level(long now) {
            if (mStatus >= android.os.PowerManager.THERMAL_STATUS_CRITICAL) return 3;
            if (mHotSince < 0 || now - mHotSince < 5_000) return 0;
            return mStatus >= android.os.PowerManager.THERMAL_STATUS_SEVERE ? 2 : 1;
        }
    }

    // One event subscription per active process. Only the background handler touches
    // registration state. The single delayed task removes the listener; it never samples.
    private static final class ThermalWatch implements Runnable {
        static final ThermalWatch INSTANCE = new ThermalWatch();
        final ThermalHistory history = new ThermalHistory();
        private final android.os.Handler mHandler =
                com.android.internal.os.BackgroundThread.getHandler();
        private android.os.PowerManager mPower;
        private android.os.PowerManager.OnThermalStatusChangedListener mListener;
        private static final long IDLE_MS = 60_000;
        private volatile boolean mUnavailable;
        private boolean mActive;
        private long mDeadline;

        synchronized void use(Context context) {
            if (mUnavailable) return;
            // Warm starts only move a deadline. No new runnable, queue scan or IPC.
            mDeadline = android.os.SystemClock.uptimeMillis() + IDLE_MS;
            if (mActive) return;
            Context app = context.getApplicationContext();
            if (app == null) return;
            mActive = true;
            mHandler.post(() -> watch(app));
        }

        private void watch(Context app) {
            if (mUnavailable) return;
            if (mPower == null) {
                try {
                    android.os.PowerManager pm = app.getSystemService(android.os.PowerManager.class);
                    if (pm == null) {
                        mUnavailable = true;
                        return;
                    }
                    mListener = new android.os.PowerManager.OnThermalStatusChangedListener() {
                        @Override
                        public void onThermalStatusChanged(int status) {
                            if (mListener == this) {
                                history.record(android.os.SystemClock.elapsedRealtime(), status);
                            }
                        }
                    };
                    pm.addThermalStatusListener(
                            com.android.internal.os.BackgroundThread.getExecutor(), mListener);
                    mPower = pm;
                } catch (RuntimeException ignored) {
                    mListener = null;
                    mUnavailable = true;
                    return;
                }
            }
            mHandler.postDelayed(this, IDLE_MS);
        }

        @Override
        public void run() {
            synchronized (this) {
                long remaining = mDeadline - android.os.SystemClock.uptimeMillis();
                if (remaining > 0) {
                    mHandler.postDelayed(this, remaining);
                    return;
                }
                mActive = false;
            }
            try {
                mPower.removeThermalStatusListener(mListener);
            } catch (RuntimeException ignored) {
                // Never accumulate duplicate listeners if the service is unavailable.
                mUnavailable = true;
            } finally {
                mListener = null;
                mPower = null;
                history.record(0L, android.os.PowerManager.THERMAL_STATUS_NONE);
            }
        }
    }

    public static int thermalLevel(Context context) {
        ThermalWatch watch = ThermalWatch.INSTANCE;
        watch.use(context);
        return watch.history.level(android.os.SystemClock.elapsedRealtime());
    }

    // Keep the live view and animator at native speed. Only coalesce expensive filter
    // snapshots within a time slot, using the newest progress on the next update.
    static int maskRate(int level) {
        return level == 0 ? 0 : level == 1 ? 60 : level == 2 ? 45 : 30;
    }

    private static final MaskPool VIEW_MASKS = new MaskPool();

    private static final class ToastInput {
        // Immutable identity input. The outer blend and animated uniforms still vary.
        static final RenderEffect ALPHA = RenderEffect.createOffsetEffect(0f, 0f);
    }

    private static RuntimeShader viewMask(View view, int style) {
        int accent = isSignatureStyle(style) ? signatureAccent(view.getContext())
                : style >= GRAVITY_WELL ? gravityAccent(view.getContext()) : 0;
        return VIEW_MASKS.acquire(style, accent);
    }

    private static RuntimeShader createMask(int style, int accent) {
        switch (style) {
            case PIXEL_DISSOLVE: return pixelMask();
            case FRACTURE: return viewFractureMask();
            case LIQUID_PEEL: return liquidPeelMask();
        }
        if (isSignatureStyle(style)) return signatureMask(style, accent);
        switch (style) {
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
        bindViewMask(animator, view, style, enter, false);
    }

    private static void bindViewMask(ValueAnimator animator, View view, int style, boolean enter,
            boolean toast) {
        class Mask extends AnimatorListenerAdapter implements ValueAnimator.AnimatorUpdateListener {
            private RuntimeShader mMask;
            private boolean mFailed;
            private int mWidth, mHeight;
            private float mLastVisibility = Float.NaN;
            private int mRate;
            private long mStartNanos, mLastSlot;

            @Override
            public void onAnimationStart(Animator animation) {
                mFailed = false;
                mRate = maskRate(thermalLevel(view.getContext()));
                mStartNanos = mRate == 0 ? 0L : System.nanoTime();
                mLastSlot = -1;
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
                    if (mMask != null) clear();
                    view.setAlpha(visibility);
                    return;
                }
                // Do not build a filter for a fully transparent frame. A fully visible
                // toast still needs its original DST_IN alpha, including rounded edges.
                if (visibility == 0f || (!toast && visibility == 1f)) {
                    if (mMask != null) clear();
                    view.setAlpha(visibility);
                    return;
                }
                boolean sameSize = w == mWidth && h == mHeight;
                if (sameSize && visibility == mLastVisibility) return;
                if (mRate != 0) {
                    long slot = (System.nanoTime() - mStartNanos) * mRate / 1_000_000_000L;
                    if (sameSize && slot == mLastSlot && visibility < 1f) return;
                    mLastSlot = slot;
                }
                try {
                    if (mMask == null) mMask = viewMask(view, style);
                    if (w != mWidth || h != mHeight) {
                        mMask.setFloatUniform("size", w, h);
                        mWidth = w;
                        mHeight = h;
                    }
                    mMask.setFloatUniform("visibility", visibility);
                    RenderEffect effect = RenderEffect.createRuntimeShaderEffect(mMask, "page");
                    if (toast) {
                        // The live toast background supplies the alpha, including rounded
                        // corners, icon padding and the second line of a longer message.
                        effect = RenderEffect.createBlendModeEffect(effect,
                                ToastInput.ALPHA, android.graphics.BlendMode.DST_IN);
                    }
                    view.setRenderEffect(effect);
                    mLastVisibility = visibility;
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
                    if (!mFailed) VIEW_MASKS.recycle(style, mMask);
                    mMask = null;
                }
                mLastVisibility = Float.NaN;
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
        return viewAnimator(view, style, enter, duration, slidePx, false);
    }

    public static Animator toastAnimator(View view, int style, boolean enter, long duration) {
        return viewAnimator(view, style, enter, duration, 0f, true);
    }

    private static Animator viewAnimator(View view, int style, boolean enter, long duration,
            float slidePx, boolean toast) {
        ValueAnimator animator = ValueAnimator.ofFloat(enter ? 0f : 1f, enter ? 1f : 0f);
        animator.setDuration(duration);
        if (isSurfaceStyle(style)) {
            animator.setInterpolator(new android.view.animation.LinearInterpolator());
            bindViewMask(animator, view, style, enter, toast);
            return animator;
        }
        animator.setInterpolator(enter ? new DecelerateInterpolator()
                : new AccelerateInterpolator());
        animator.addUpdateListener(value -> {
            float fraction = value.getAnimatedFraction();
            applyViewProgress(view, style, enter ? fraction : 1f - fraction, enter,
                    toast ? view.getHeight() * .24f : slidePx, toast);
        });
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
