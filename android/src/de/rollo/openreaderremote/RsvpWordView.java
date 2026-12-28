package de.rollo.openreaderremote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/** Fixed visual recognition point, with theme-aware accent and reading color. */
final class RsvpWordView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final AppearanceSettings appearance;
    private String word="";
    RsvpWordView(Context c,AppearanceSettings appearance){super(c);this.appearance=appearance;paint.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
    void word(String value){if(word.equals(value))return;word=value;setContentDescription(value);invalidate();}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);if(word.isEmpty())return;
        float density=getResources().getDisplayMetrics().scaledDensity;
        int first=RsvpCursor.focus(word),end=word.offsetByCodePoints(first,1);
        String left=word.substring(0,first),center=word.substring(first,end),right=word.substring(end);
        float pivot=getWidth()*0.43f,y=getHeight()*0.48f;
        paint.setTextSize(Math.max(32,appearance.readingSize*2)*density);
        float l=paint.measureText(left),c=paint.measureText(center),r=paint.measureText(right);
        float ratio=Math.min(1f,Math.min((pivot-12)/(Math.max(1,l+c/2)),(getWidth()-pivot-12)/(Math.max(1,r+c/2))));
        if(ratio<=0)return;paint.setTextSize(paint.getTextSize()*ratio);
        l=paint.measureText(left);c=paint.measureText(center);
        float baseline=y-(paint.ascent()+paint.descent())/2;
        paint.setColor(appearance.readingColor);canvas.drawText(left,pivot-c/2-l,baseline,paint);
        paint.setColor(appearance.palette.accent);canvas.drawText(center,pivot-c/2,baseline,paint);
        paint.setColor(appearance.readingColor);canvas.drawText(right,pivot+c/2,baseline,paint);
        paint.setColor(appearance.palette.border);paint.setStrokeWidth(Math.max(1,density));float gap=paint.getTextSize()*0.85f;
        canvas.drawLine(pivot,y-gap,pivot,y-gap-6*density,paint);canvas.drawLine(pivot,y+gap,pivot,y+gap+6*density,paint);
    }
}
