package fr.noteit.local;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;

final class EditorGlyph extends View {
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String shape;
    private int color;

    EditorGlyph(Context context, String shape, int color) {
        super(context);
        this.shape = shape;
        this.color = color;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void tint(int value) {
        color = value;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float side = Math.min(Ui.dp(getContext(), 24), Math.min(getWidth(), getHeight()));
        canvas.save();
        canvas.translate((getWidth() - side) / 2f, (getHeight() - side) / 2f);
        canvas.scale(side / 24f, side / 24f);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1.8f);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setColor(color);
        switch (shape) {
            case "back":
                path(canvas, 14.5f, 4.5f, 7f, 12f, 14.5f, 19.5f);
                break;
            case "read":
                canvas.drawRoundRect(4f, 3f, 20f, 21f, 2f, 2f, pen);
                path(canvas, 8, 8, 16, 8);
                path(canvas, 8, 12, 16, 12);
                path(canvas, 8, 16, 13, 16);
                break;
            case "edit":
                path(canvas, 4, 20, 8.5f, 19, 20, 7.5f, 16.5f, 4, 5, 15.5f, 4, 20);
                path(canvas, 14.5f, 6, 18, 9.5f);
                break;
            case "text":
                path(canvas, 3.5f, 7, 3.5f, 5, 20.5f, 5, 20.5f, 7);
                path(canvas, 12, 5, 12, 19);
                path(canvas, 8.5f, 19, 15.5f, 19);
                break;
            case "check":
                canvas.drawRoundRect(3.5f, 3.5f, 20.5f, 20.5f, 3.5f, 3.5f, pen);
                path(canvas, 7.5f, 12.2f, 10.5f, 15.2f, 16.8f, 8.7f);
                break;
            case "remove":
                path(canvas, 7, 7, 17, 17);
                path(canvas, 17, 7, 7, 17);
                break;
            case "bold":
            case "italic":
                boolean bold = shape.equals("bold");
                pen.setStyle(Paint.Style.FILL);
                pen.setTextAlign(Paint.Align.CENTER);
                pen.setTypeface(Typeface.create(bold ? "sans-serif" : "serif",
                        bold ? Typeface.BOLD : Typeface.ITALIC));
                pen.setTextSize(20);
                canvas.drawText(bold ? "G" : "I", 12, 19, pen);
                break;
        }
        canvas.restore();
    }

    private void path(Canvas canvas, float... points) {
        Path path = new Path();
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) {
            path.lineTo(points[i], points[i + 1]);
        }
        canvas.drawPath(path, pen);
    }
}
