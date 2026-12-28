package de.rollo.openreaderremote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.text.TextUtils;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Fixed reading viewport over a fully laid-out sentence; no timing-based text approximation. */
final class PreviewSentenceView extends FrameLayout {
    private final ReaderSentenceView text;
    private final AppearanceSettings appearance;
    private int lines=4,first=-1,end=-1;
    PreviewSentenceView(Context context,AppearanceSettings appearance,int lineGap){
        super(context);
        this.appearance=appearance;
        setClipChildren(true);setClipToPadding(true);
        text=new ReaderSentenceView(context);
        text.setTextSize(Math.max(18,appearance.readingSize));text.setTextColor(appearance.readingColor);
        text.setLineSpacing(lineGap,1.05f);
        addView(text,new FrameLayout.LayoutParams(-1,-2));
        setLines(4);
    }
    void setLines(int count){
        lines=Math.max(1,count);
        text.setMinLines(lines);
        // Keep the entire layout available when following a spoken word.
        // Without highlights, retain the original ellipsized preview.
        text.setMaxLines(appearance.wordHighlight?Integer.MAX_VALUE:lines);
        text.setEllipsize(appearance.wordHighlight?null:TextUtils.TruncateAt.END);
        requestLayout();
    }
    CharSequence getText(){return text.getText();}
    void setText(String value){
        resetPosition();
        text.setText(value,appearance.wordHighlight?TextView.BufferType.SPANNABLE:TextView.BufferType.NORMAL);
    }
    void resetPosition(){markWord(-1,-1);scrollTo(0,0);}
    void markWord(int start,int finish){
        first=start;end=finish;text.markWord(start,finish,appearance);
        followWord();
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        // Measure the sentence at its real width, with no vertical cap. Cap
        // only the enclosing viewport, not the TextView or its line layout.
        text.measure(widthSpec,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        int height=text.getMeasuredHeight();
        if(appearance.wordHighlight){
            Paint.FontMetricsInt fm=text.getPaint().getFontMetricsInt();
            int finalLine=text.getIncludeFontPadding()?fm.bottom-fm.top:fm.descent-fm.ascent;
            height=PlayerScreenModel.previewHeight(lines,text.getLineHeight(),finalLine,text.getCompoundPaddingTop()+text.getCompoundPaddingBottom());
        }
        setMeasuredDimension(resolveSize(text.getMeasuredWidth(),widthSpec),resolveSize(height,heightSpec));
    }
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
        text.layout(0,0,getWidth(),text.getMeasuredHeight());
        followWord();
    }
    private void followWord(){
        if(!appearance.wordHighlight||getHeight()<=0)return;
        Layout layout=text.getLayout();int top=-1,bottom=-1;
        if(layout!=null&&first>=0&&end>first&&end<=layout.getText().length()){
            int a=layout.getLineForOffset(first),b=layout.getLineForOffset(end-1);
            int pad=text.getTotalPaddingTop();
            // The marker is slightly rounded/stroked beyond the glyphs;
            // follow its full line, not merely the word baseline.
            top=pad+layout.getLineTop(a);
            bottom=pad+layout.getLineBottom(b);
        }
        int next=PlayerScreenModel.followPreview(getScrollY(),getHeight(),text.getHeight(),top,bottom);
        if(next!=getScrollY())scrollTo(0,next);
    }
    @Override protected void dispatchDraw(Canvas canvas){
        int saved=canvas.save();
        canvas.clipRect(getScrollX(),getScrollY(),getScrollX()+getWidth(),getScrollY()+getHeight());
        super.dispatchDraw(canvas);
        canvas.restoreToCount(saved);
    }
}
