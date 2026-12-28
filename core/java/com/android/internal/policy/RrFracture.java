// SPDX-License-Identifier: Apache-2.0
package com.android.internal.policy;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

import java.util.Random;

/** Reversible window shards shared by WM Shell and the Animation Studio sample. @hide */
public final class RrFracture {
    private final Paint mGlass = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint mEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Shard[] mShards;
    private final Bitmap mPage;

    public RrFracture(Bitmap page) {
        mPage = page;
        mGlass.setShader(new BitmapShader(page, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        mEdge.setStyle(Paint.Style.STROKE);
        mEdge.setColor(0xffffedf6);
        int w = page.getWidth();
        int h = page.getHeight();
        float unit = Math.min(w, h);
        mEdge.setStrokeWidth(Math.max(1f, unit / 390f));
        int cols = w > h ? 6 : 4;
        int rows = w > h ? 4 : 6;
        int stride = cols + 1;
        float[] x = new float[stride * (rows + 1)];
        float[] y = new float[x.length];
        Random rng = new Random(37);
        // Shared vertices keep the triangles watertight before the pieces separate.
        for (int j = 0; j <= rows; j++) {
            for (int i = 0; i <= cols; i++) {
                int n = j * stride + i;
                x[n] = w * (i + (i == 0 || i == cols ? 0f : jitter(rng))) / cols;
                y[n] = h * (j + (j == 0 || j == rows ? 0f : jitter(rng))) / rows;
            }
        }
        mShards = new Shard[2 * cols * rows];
        int index = 0;
        for (int j = 0; j < rows; j++) {
            for (int i = 0; i < cols; i++) {
                int a = j * stride + i;
                int b = a + 1;
                int c = a + stride;
                int d = c + 1;
                boolean flip = rng.nextBoolean();
                int start = flip ? b : a;
                int end = flip ? c : d;
                mShards[index++] = new Shard(x, y, start, end, flip ? a : b, w, h, rng);
                mShards[index++] = new Shard(x, y, start, end, flip ? d : c, w, h, rng);
            }
        }
    }

    private static float jitter(Random rng) {
        return (rng.nextFloat() - .5f) * .46f;
    }

    /** Visibility is supplied by the existing window animator, in either direction. */
    public void draw(Canvas canvas, float visibility) {
        if (visibility <= 0f) return;
        if (visibility >= 1f) {
            canvas.drawBitmap(mPage, 0f, 0f, null);
            return;
        }
        float time = 1f - visibility;
        for (Shard s : mShards) {
            float u = Math.max(0f, (time - s.delay) / (1f - s.delay));
            float travel = u * (float) Math.sqrt(u);
            float alpha = Math.min(1f, (1f - u) * 2.6f);
            mGlass.setAlpha(Math.round(255f * alpha));
            if (u == 0f) {
                // Stationary shards already use page coordinates and have no edge.
                canvas.drawPath(s.path, mGlass);
                continue;
            }
            int save = canvas.save();
            canvas.translate(s.cx + s.dx * travel, s.cy + s.dy * travel);
            canvas.rotate(s.spin * u);
            float scale = 1f + s.depth * u;
            canvas.scale(scale * (float) Math.cos(s.tilt * u), scale);
            canvas.translate(-s.cx, -s.cy);
            canvas.drawPath(s.path, mGlass);
            if (u > 0f) {
                mEdge.setAlpha(Math.round(210f * alpha * Math.min(1f, u * 8f)));
                canvas.drawPath(s.path, mEdge);
            }
            canvas.restoreToCount(save);
        }
    }

    private static final class Shard {
        final Path path = new Path();
        final float cx, cy, dx, dy, delay, spin, tilt, depth;

        Shard(float[] x, float[] y, int a, int b, int c, int w, int h, Random rng) {
            path.moveTo(x[a], y[a]);
            path.lineTo(x[b], y[b]);
            path.lineTo(x[c], y[c]);
            path.close();
            cx = (x[a] + x[b] + x[c]) / 3f;
            cy = (y[a] + y[b] + y[c]) / 3f;
            float vx = cx / w - .46f;
            float vy = cy / h - .44f;
            float radius = (float) Math.hypot(vx, vy);
            delay = .32f * radius + rng.nextFloat() * .06f;
            float distance = (.58f + rng.nextFloat() * .58f) / Math.max(.04f, radius);
            dx = w * (vx * distance + jitter(rng));
            dy = h * (vy * distance + jitter(rng));
            spin = jitter(rng) * 490f;
            tilt = .65f + rng.nextFloat() * 1.45f;
            depth = -.4f + rng.nextFloat() * .95f;
        }
    }
}
