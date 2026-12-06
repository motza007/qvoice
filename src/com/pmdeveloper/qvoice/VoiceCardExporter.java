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
import android.text.TextPaint;

import java.io.File;
import java.io.FileOutputStream;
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
        c.drawRoundRect(new RectF(56, 72, W - 56, H - 72), 42, 42, card);

        TextPaint h1 = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        h1.setColor(Color.parseColor("#111026"));
        h1.setTypeface(Typeface.DEFAULT_BOLD);
        h1.setTextSize(44f);
        String ttl = note.title != null && !note.title.isEmpty() ? note.title : "Meeting Minutes";
        if (ttl.length() > 34) ttl = ttl.substring(0, 33) + "…";
        c.drawText(ttl, 104, 166, h1);

        TextPaint sub = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        sub.setColor(Color.parseColor("#6D28D9"));
        sub.setTypeface(Typeface.DEFAULT_BOLD);
        sub.setTextSize(26f);
        c.drawText("QVoice · OpenThai2.1 Offline Minutes", 104, 214, sub);

        Paint rowBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        TextPaint lineP = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        lineP.setColor(Color.parseColor("#1E1B4B"));
        lineP.setTextSize(28f);

        float y = 268f;
        List<String> items = !note.actionItems.isEmpty() ? note.actionItems : note.summaryBullets;
        int max = Math.min(7, items.size());
        for (int i = 0; i < max; i++) {
            rowBg.setColor(Color.parseColor("#F5F3FF"));
            c.drawRoundRect(new RectF(96, y, W - 96, y + 124), 22, 22, rowBg);
            String ln = items.get(i);
            if (ln.length() > 48) ln = ln.substring(0, 47) + "…";
            c.drawText((i + 1) + ". " + ln, 128, y + 72, lineP);
            y += 142f;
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
