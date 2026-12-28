package de.rollo.openreaderremote;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.widget.Button;
import android.view.Gravity;
import android.text.TextUtils;
import android.text.TextPaint;

/** Small, high-contrast line icons with ordinary Button accessibility and hit targets. */
final class PlayerIconButton extends Button {
    enum Icon { LIBRARY, CHAPTERS, BOOKMARK, HEADPHONES, MONITOR, SETTINGS, MORE, DOWNLOAD, STORED, FOLDER, CHECKING }
    private final IconDrawable glyph;
    PlayerIconButton(Context c,Icon icon,String label,int color){
        super(c);setText(label);setAllCaps(false);setTextSize(13);setTypeface(Typeface.DEFAULT,Typeface.NORMAL);setTextColor(color);setGravity(Gravity.CENTER);setMinWidth(0);setMinimumWidth(0);setMinimumHeight(0);setPadding(0,0,0,0);
        int size=Math.round(24*getResources().getDisplayMetrics().density);glyph=new IconDrawable(icon,size,color);
        if(label.isEmpty())setCompoundDrawablesWithIntrinsicBounds(null,glyph,null,null);
    }
    void setIconColor(int color){glyph.color=color;glyph.invalidateSelf();invalidate();}
    // Android's compound top drawable uses the top edge of the view rather than
    // centering the whole icon-and-label stack. Draw the labeled stack together
    // and leave the actual Button text available to accessibility services.
    @Override protected void onDraw(Canvas c){
        if(glyph==null){super.onDraw(c);return;}
        if(getText().length()==0){
            if(glyph.icon==Icon.DOWNLOAD||glyph.icon==Icon.STORED||glyph.icon==Icon.FOLDER||glyph.icon==Icon.CHECKING){
                int size=Math.min(glyph.size,Math.min(getWidth(),getHeight())),x=(getWidth()-size)/2,y=(getHeight()-size)/2;
                if(size>0){glyph.setBounds(x,y,x+size,y+size);glyph.draw(c);}return;
            }
            super.onDraw(c);return;
        }
        float density=getResources().getDisplayMetrics().density;
        int w=getWidth(),h=getHeight();if(w<=0||h<=0)return;
        TextPaint labelPaint=getPaint();labelPaint.setColor(getCurrentTextColor());
        String label=TextUtils.ellipsize(getText(),labelPaint,Math.max(0,w-4*density),TextUtils.TruncateAt.END).toString();
        Paint.FontMetrics fm=labelPaint.getFontMetrics();float labelHeight=fm.descent-fm.ascent;
        float gap=Math.min(5*density,Math.max(0,h-labelHeight));
        int size=Math.min(glyph.size,Math.max(0,(int)Math.min(w,h-labelHeight-gap)));
        float top=PlayerScreenModel.iconGroupTop(h,size,gap,labelHeight);
        int x=(w-size)/2,y=Math.round(top);glyph.setBounds(x,y,x+size,y+size);
        if(size>0)glyph.draw(c);
        float baseline=top+size+gap-fm.ascent;
        c.drawText(label,(w-labelPaint.measureText(label))/2f,baseline,labelPaint);
    }
    private static final class IconDrawable extends Drawable {
        final Icon icon;final int size;int color;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();
        IconDrawable(Icon icon,int size,int color){this.icon=icon;this.size=size;this.color=color;}
        public int getIntrinsicWidth(){return size;}public int getIntrinsicHeight(){return size;}
        public void setAlpha(int a){p.setAlpha(a);}public void setColorFilter(ColorFilter f){p.setColorFilter(f);}public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        private void line(Canvas c,float... xy){path.reset();path.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);c.drawPath(path,p);}
        public void draw(Canvas c){
            Rect b=getBounds();c.save();c.translate(b.left,b.top);c.scale(b.width()/24f,b.height()/24f);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.9f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            switch(icon){
                case LIBRARY:line(c,3,4,9,4,12,6,15,4,21,4,21,19,15,19,12,21,9,19,3,19,3,4);line(c,12,6,12,21);break;
                case CHAPTERS:for(int y=5;y<=19;y+=7){c.drawLine(8,y,21,y,p);c.drawCircle(3,y,.8f,p);}break;
                case BOOKMARK:line(c,6,3,18,3,18,21,12,17,6,21,6,3);break;
                case HEADPHONES:c.drawArc(3,3,21,21,180,180,false,p);c.drawRoundRect(3,12,8,21,2,2,p);c.drawRoundRect(16,12,21,21,2,2,p);break;
                case MONITOR:c.drawRoundRect(2,3,22,17,2,2,p);line(c,12,17,12,21);c.drawLine(7,21,17,21,p);break;
                case SETTINGS:c.drawCircle(12,12,7,p);c.drawCircle(12,12,2.7f,p);for(int i=0;i<8;i++){c.save();c.rotate(i*45,12,12);c.drawLine(12,2,12,5,p);c.restore();}break;
                case DOWNLOAD:line(c,12,3,12,15);line(c,7,10,12,15,17,10);line(c,4,16,4,21,20,21,20,16);break;
                case STORED:c.drawRoundRect(5,2,19,22,2,2,p);line(c,8,11,11,14,16,8);c.drawLine(10,19,14,19,p);break;
                case CHECKING:c.drawCircle(12,12,8,p);line(c,12,7,12,12,16,14);break;
                case FOLDER:line(c,3,7,3,4,10,4,13,7,21,7,21,20,3,20,3,7);break;
                case MORE:p.setStyle(Paint.Style.FILL);for(int y=5;y<=19;y+=7)c.drawCircle(12,y,1.7f,p);break;
            }c.restore();
        }
    }
}
