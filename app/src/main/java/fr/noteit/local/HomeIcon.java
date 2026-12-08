package fr.noteit.local;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Small line icons drawn in a 24-unit viewport. */
final class HomeIcon extends View {
    enum Shape { MENU, SEARCH, GRID, LIST, PLUS, PAGE, FOLDER, TRASH, PIN, MORE, BACK, EMPTY, SELECT, RESTORE }

    private final Shape shape;
    private final int tint;
    private final int glyphDp;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    HomeIcon(Context context, Shape shape, int tint, int glyphDp) {
        super(context);
        this.shape = shape;
        this.tint = tint;
        this.glyphDp = glyphDp;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        int size = Math.min(Ui.dp(getContext(), glyphDp), Math.min(getWidth(), getHeight()));
        c.save();
        c.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        c.scale(size / 24f, size / 24f);
        p.setColor(tint);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.75f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        switch (shape) {
            case SELECT:
                c.drawRoundRect(3,3,21,21,3,3,p);
                c.drawLine(7.5f,12,10.5f,15,p);
                c.drawLine(10.5f,15,16.5f,8.5f,p);
                break;
            case RESTORE:
                c.drawLine(4,5,4,10,p);
                c.drawLine(4,10,9,10,p);
                c.drawArc(4,5,20,20,210,270,false,p);
                break;
            case MENU:
                for (int y = 6; y <= 18; y += 6) c.drawLine(4,y,20,y,p);
                break;
            case SEARCH:
                c.drawCircle(10.2f,10.2f,6.6f,p);
                c.drawLine(15.6f,15.6f,21,21,p);
                break;
            case GRID:
                for (int x : new int[]{3,14}) for (int y : new int[]{3,14})
                    c.drawRoundRect(x,y,x+7,y+7,1.4f,1.4f,p);
                break;
            case LIST:
                for (int y : new int[]{5,12,19}) {
                    c.drawLine(9,y,20,y,p);
                    c.drawPoint(4,y,p);
                }
                break;
            case PLUS:
                c.drawLine(5,12,19,12,p);
                c.drawLine(12,5,12,19,p);
                break;
            case PAGE:
                c.drawRoundRect(5,2.5f,19,21.5f,2.4f,2.4f,p);
                c.drawLine(8.7f,9,15.7f,9,p);
                c.drawLine(8.7f,13,14,13,p);
                break;
            case FOLDER:
                Path folder = new Path();
                folder.moveTo(3,7); folder.quadTo(3,5,5,5);
                folder.lineTo(9.5f,5); folder.lineTo(12,7.5f); folder.lineTo(19,7.5f);
                folder.quadTo(21,7.5f,21,9.5f); folder.lineTo(21,17.5f);
                folder.quadTo(21,19.5f,19,19.5f); folder.lineTo(5,19.5f);
                folder.quadTo(3,19.5f,3,17.5f); folder.close();
                c.drawPath(folder,p);
                break;
            case TRASH:
                c.drawLine(4,6,20,6,p);
                c.drawLine(9,3,15,3,p);
                c.drawRoundRect(6,6,18,21,2,2,p);
                c.drawLine(10,10,10,16,p);
                c.drawLine(14,10,14,16,p);
                break;
            case PIN:
                Path pin = new Path();
                pin.moveTo(8,3); pin.lineTo(16,3); pin.lineTo(15,9);
                pin.lineTo(18,13); pin.lineTo(18,14); pin.lineTo(6,14);
                pin.lineTo(6,13); pin.lineTo(9,9); pin.close();
                c.drawPath(pin,p); c.drawLine(12,14,12,21,p);
                break;
            case MORE:
                p.setStyle(Paint.Style.FILL);
                for (int x : new int[]{5,12,19}) c.drawCircle(x,12,1.5f,p);
                break;
            case BACK:
                c.drawLine(4,12,20,12,p);
                c.drawLine(4,12,11,5,p);
                c.drawLine(4,12,11,19,p);
                break;
            case EMPTY:
                // A stack of pages, drawn locally so the empty state also works offline.
                c.save();
                c.rotate(-11,11,13);
                p.setStrokeWidth(.65f); p.setAlpha(100);
                c.drawRoundRect(4.5f,4.5f,17.5f,21,1.7f,1.7f,p);
                c.restore();
                c.save();
                c.rotate(5,13,12);
                p.setStyle(Paint.Style.FILL); p.setColor(Ui.surface(getContext()));
                c.drawRoundRect(7,3,20,19.5f,1.7f,1.7f,p);
                p.setColor(tint); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(.8f);
                c.drawRoundRect(7,3,20,19.5f,1.7f,1.7f,p);
                for (float y : new float[]{7.5f,10.3f,13.1f})
                    c.drawLine(10,y,y == 13.1f ? 14.3f : 17,y,p);
                c.restore();
                break;
        }
        c.restore();
    }
}
