package de.rollo.openreaderremote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.TextUtils;
import android.widget.Button;

/** Font-independent media icons; use normal Button semantics and touch feedback. */
final class TransportButton extends Button {
    enum Icon { PLAY, PAUSE, PREVIOUS, NEXT, MINUS, PLUS }
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path triangle=new Path();
    private final float size;
    private Icon icon;
    TransportButton(Context context,Icon icon,String label,int sizeDp){
        super(context);size=sizeDp*getResources().getDisplayMetrics().density;
        setText("");setMinWidth(0);setIcon(icon,label);
    }
    void setIcon(Icon next,String label){
        if(!TextUtils.equals(getContentDescription(),label)){setContentDescription(label);setTooltipText(label);}
        if(icon!=next){icon=next;invalidate();}
    }
    private void triangle(Canvas c,float x1,float y1,float x2,float y2,float x3,float y3){
        triangle.reset();triangle.moveTo(x1,y1);triangle.lineTo(x2,y2);triangle.lineTo(x3,y3);triangle.close();c.drawPath(triangle,paint);
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);if(icon==null)return;
        float actual=Math.min(size,Math.min(getWidth(),getHeight())*.8f);if(actual<=0)return;
        paint.setColor(getCurrentTextColor());paint.setStyle(Paint.Style.FILL);
        c.save();c.translate((getWidth()-actual)/2f,(getHeight()-actual)/2f);c.scale(actual/24f,actual/24f);
        switch(icon){
            case PLAY:triangle(c,7,3,7,21,21,12);break;
            case PAUSE:c.drawRoundRect(5,3,10,21,1,1,paint);c.drawRoundRect(14,3,19,21,1,1,paint);break;
            case PREVIOUS:c.drawRoundRect(3,4,6,20,0.8f,0.8f,paint);triangle(c,19,4,19,20,7,12);break;
            case MINUS:c.drawRoundRect(4,10.5f,20,13.5f,1.5f,1.5f,paint);break;
            case PLUS:c.drawRoundRect(4,10.5f,20,13.5f,1.5f,1.5f,paint);c.drawRoundRect(10.5f,4,13.5f,20,1.5f,1.5f,paint);break;
            case NEXT:triangle(c,5,4,5,20,17,12);c.drawRoundRect(18,4,21,20,0.8f,0.8f,paint);break;
        }
        c.restore();
    }
}
