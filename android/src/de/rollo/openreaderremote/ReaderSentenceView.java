package de.rollo.openreaderremote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.Layout;
import android.text.Spannable;
import android.text.style.ForegroundColorSpan;
import android.widget.TextView;

/** Rounded word marker follows the text layout without changing glyph widths or wrapping. */
final class ReaderSentenceView extends TextView {
    private final Paint marker=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path selection=new Path();
    private int first=-1,end=-1;
    ReaderSentenceView(Context context){super(context);}
    void markWord(int start,int finish,AppearanceSettings appearance){
        CharSequence value=getText();
        if(value instanceof Spannable){
            Spannable spans=(Spannable)value;
            for(ForegroundColorSpan span:spans.getSpans(0,spans.length(),ForegroundColorSpan.class))spans.removeSpan(span);
            if(appearance.wordHighlight&&start>=0&&finish>start&&finish<=spans.length()){
                first=start;end=finish;
                spans.setSpan(new ForegroundColorSpan(appearance.palette.onAccent),start,finish,Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                float density=getResources().getDisplayMetrics().density;
                marker.setColor(appearance.palette.accent);
                marker.setStyle(Paint.Style.FILL_AND_STROKE);
                marker.setStrokeWidth(1.5f*density);
                marker.setStrokeJoin(Paint.Join.ROUND);
                marker.setPathEffect(new CornerPathEffect((appearance.compact?2f:5f)*density));
                invalidate();return;
            }
        }
        first=end=-1;invalidate();
    }
    @Override protected void onDraw(Canvas canvas){
        Layout layout=getLayout();
        if(first>=0&&end>first&&end<=length()&&layout!=null&&end<=layout.getText().length()){
            selection.reset();layout.getSelectionPath(first,end,selection);
            canvas.save();canvas.translate(getTotalPaddingLeft(),getTotalPaddingTop());canvas.drawPath(selection,marker);canvas.restore();
        }
        super.onDraw(canvas);
    }
}
