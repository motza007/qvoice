package com.pmdeveloper.qvoice;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates crisp 1080x1350 Meeting Minutes PNG cards ready to share in LINE groups.
 */
public final class VoiceCardExporter {
    private VoiceCardExporter() {}

    public static File exportMinutesPng(Context ctx, VoiceModels.VoiceNote note) throws Exception {
        int W = 1080, H = 1350;
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);

        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setShader(new LinearGradient(0, 0, W, H,
                Color.parseColor("#311068"), Color.parseColor("#0E7490"), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, bgPaint);

        Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
        card.setColor(Color.parseColor("#FAFFFFFF"));
        c.drawRoundRect(new RectF(56, 68, W - 56, H - 68), 42, 42, card);

        TextPaint h1 = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        h1.setColor(Color.parseColor("#111026"));
        h1.setTypeface(Typeface.DEFAULT_BOLD);
        h1.setTextSize(42f);
        String ttl = note.title != null && !note.title.isEmpty() ? note.title : "Meeting Minutes";
        if (ttl.length() > 54) ttl = ttl.substring(0, 53) + "…";
        StaticLayout titleLayout = StaticLayout.Builder.obtain(ttl, 0, ttl.length(), h1, W - 208)
                .setMaxLines(2).setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
        c.save();
        c.translate(104, 114);
        titleLayout.draw(c);
        c.restore();

        float subY = 114 + titleLayout.getHeight() + 14;
        TextPaint sub = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        sub.setColor(Color.parseColor("#6D28D9"));
        sub.setTypeface(Typeface.DEFAULT_BOLD);
        sub.setTextSize(25f);
        c.drawText("QVoice · OpenThai2.1 · " + AppLang.formatDuration(ctx, note.durationSec), 104, subY + 26, sub);

        Paint rowBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        TextPaint lineP = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        lineP.setColor(Color.parseColor("#1E1B4B"));
        lineP.setTextSize(27f);

        List<String> combined = new ArrayList<>();
        for (String a : note.actionItems) {
            if (combined.size() >= 3) break;
            combined.add("☐ " + a);
        }
        for (String s : note.summaryBullets) {
            if (combined.size() >= 6) break;
            combined.add("• " + s);
        }
        if (combined.isEmpty() && note.transcript != null && !note.transcript.isEmpty()) {
            combined.add(note.transcript.length() > 120 ? note.transcript.substring(0, 119) + "…" : note.transcript);
        }

        float y = subY + 56f;
        for (String raw : combined) {
            String ln = raw.length() > 110 ? raw.substring(0, 109) + "…" : raw;
            StaticLayout rowLayout = StaticLayout.Builder.obtain(ln, 0, ln.length(), lineP, W - 256)
                    .setMaxLines(3).setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
            float boxH = Math.max(88f, rowLayout.getHeight() + 36f);
            if (y + boxH > H - 96) break;
            rowBg.setColor(Color.parseColor("#F5F3FF"));
            c.drawRoundRect(new RectF(96, y, W - 96, y + boxH), 22, 22, rowBg);
            c.save();
            c.translate(128, y + 18f);
            rowLayout.draw(c);
            c.restore();
            y += boxH + 16f;
        }

        File out = new File(VoiceShareProvider.getSharedDir(ctx), "QVoice_Minutes_" + System.currentTimeMillis() + ".png");
        try (FileOutputStream fos = new FileOutputStream(out)) {
            bmp.compress(Bitmap.CompressFormat.PNG, 95, fos);
            fos.flush();
        }
        bmp.recycle();
        return out;
    }
}
