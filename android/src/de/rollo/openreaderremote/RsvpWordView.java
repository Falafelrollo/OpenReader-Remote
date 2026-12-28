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
    private RsvpStyle style;private int readingColor,focusColor;
    private final Typeface normal=Typeface.create("sans-serif",Typeface.NORMAL),bold=Typeface.create("sans-serif",Typeface.BOLD);
    private String word="";
    RsvpWordView(Context c,AppearanceSettings appearance,RsvpStyle style){super(c);this.appearance=appearance;style(style);paint.setTypeface(normal);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
    void style(RsvpStyle next){style=next;readingColor=next.colorOn(appearance.palette);focusColor=next.focusOn(appearance.palette);setBackground(appearance.box(getContext(),next.backgroundOn(appearance.palette),12));invalidate();}
    void word(String value){if(word.equals(value))return;word=value;setContentDescription(value);invalidate();}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);if(word.isEmpty())return;
        float density=getResources().getDisplayMetrics().scaledDensity;
        int first=RsvpCursor.focus(word),end=word.offsetByCodePoints(first,1);
        String left=word.substring(0,first),center=word.substring(first,end),right=word.substring(end);
        float pivot=getWidth()*0.43f,y=getHeight()*0.48f;
        paint.setTextSize(style.size*density);paint.setTypeface(normal);
        float l=paint.measureText(left),r=paint.measureText(right);paint.setTypeface(bold);float c=paint.measureText(center);paint.setTypeface(normal);
        float ratio=Math.min(1f,Math.min((pivot-12)/(Math.max(1,l+c/2)),(getWidth()-pivot-12)/(Math.max(1,r+c/2))));
        ratio=Math.min(ratio,Math.max(0,(Math.min(y,getHeight()-y)-8*density)/(Math.max(1,paint.getTextSize()*0.85f))));
        if(ratio<=0)return;paint.setTextSize(paint.getTextSize()*ratio);
        l=paint.measureText(left);paint.setTypeface(bold);c=paint.measureText(center);paint.setTypeface(normal);
        float baseline=y-(paint.ascent()+paint.descent())/2;
        paint.setColor(readingColor);canvas.drawText(left,pivot-c/2-l,baseline,paint);
        paint.setColor(focusColor);paint.setTypeface(bold);canvas.drawText(center,pivot-c/2,baseline,paint);paint.setTypeface(normal);
        paint.setColor(readingColor);canvas.drawText(right,pivot+c/2,baseline,paint);
        paint.setColor(focusColor);paint.setStrokeWidth(Math.max(1,density));float gap=paint.getTextSize()*0.85f;
        canvas.drawLine(pivot,y-gap,pivot,y-gap-6*density,paint);canvas.drawLine(pivot,y+gap,pivot,y+gap+6*density,paint);
    }
}
