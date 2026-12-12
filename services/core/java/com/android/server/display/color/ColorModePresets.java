// SPDX-License-Identifier: Apache-2.0
package com.android.server.display.color;

import android.hardware.display.ColorDisplayManager;

/** Linear-light color profiles for the managed display path. */
final class ColorModePresets {
    private ColorModePresets() {}

    // Calibrations use 255 as unity for RGB, saturation, contrast and exposure.
    // Only the final parameter is an angle in degrees.
    static float[] matrixFor(int mode) {
        switch (mode) {
            case ColorDisplayManager.COLOR_MODE_X_REALITY:
                return profile(252, 227, 228, 278, 260, 264, 0);
            case ColorDisplayManager.COLOR_MODE_TRILUMINOUS_PRO:
                return profile(250, 235, 255, 260, 260, 280, 3);
            case ColorDisplayManager.COLOR_MODE_VIVID:
                return profile(240, 240, 225, 281, 255, 262, 0);
            case ColorDisplayManager.COLOR_MODE_CINEMA:
                return profile(255, 240, 222, 248, 261, 252, 0);
            case ColorDisplayManager.COLOR_MODE_READING:
                return profile(255, 231, 205, 235, 255, 250, 0);
            default:
                return null;
        }
    }

    private static double linear(int code) {
        return Math.pow(code / 255.0, 2.2);
    }

    private static float[] profile(int red, int green, int blue, int saturation,
            int contrast, int exposure, int degrees) {
        final double angle = Math.toRadians(degrees);
        final double c = Math.cos(angle);
        final double s = Math.sin(angle);
        final double t = 1 - c;
        final double gain = linear(exposure) * contrast / 255.0;
        final double sat = saturation / 255.0;
        final float[] m = new float[16];

        // Rotate each primary about the gray axis, then scale chroma around Rec.709 luma.
        column(m, 0, gain * linear(red), sat,
                c + .213 * t - .213 * s, .213 * t + .143 * s, .213 * t - .787 * s);
        column(m, 4, gain * linear(green), sat,
                .715 * t - .715 * s, c + .715 * t + .140 * s, .715 * t + .715 * s);
        column(m, 8, gain * linear(blue), sat,
                .072 * t + .928 * s, .072 * t - .283 * s, c + .072 * t + .072 * s);
        // Contrast pivots around middle gray. The translation is achromatic.
        m[12] = m[13] = m[14] = (float) (linear(exposure) * (1 - contrast / 255.0)
                * Math.pow(0.5, 2.2));
        m[15] = 1f;

        // Bound both the primary gains and the response to white without changing hue.
        float peak = 1f;
        for (int i = 0; i < 3; i++) {
            peak = Math.max(peak, m[i] + m[i + 4] + m[i + 8] + m[i + 12]);
        }
        for (float coefficient : m) {
            peak = Math.max(peak, Math.abs(coefficient));
        }
        for (int i = 0; i < 15; i++) {
            m[i] /= peak;
        }
        return m;
    }

    private static void column(float[] m, int offset, double gain, double sat,
            double r, double g, double b) {
        final double gray = (1 - sat) * (.2126 * r + .7152 * g + .0722 * b);
        m[offset] = (float) (gain * (gray + sat * r));
        m[offset + 1] = (float) (gain * (gray + sat * g));
        m[offset + 2] = (float) (gain * (gray + sat * b));
    }
}
