package de.rollo.openreaderremote;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

/** Shared popup-list surfaces; selection, ordering and dialog callbacks remain native. */
final class PopupLists {
    private PopupLists(){}
    private static int dp(Context c,int n){return Math.round(c.getResources().getDisplayMetrics().density*n);}
    static Drawable card(Context c,AppearanceSettings style,boolean current,int inset,int verticalInset){
        AppearancePalette p=style.palette;
        GradientDrawable shape=style.box(c,current?p.accent:p.bg,10);
        if(!current)shape.setStroke(Math.max(1,dp(c,1)),AppearancePalette.mix(p.bg,p.border,55));
        RippleDrawable ripple=new RippleDrawable(ColorStateList.valueOf(style.ripple(current)),shape,null);
        return new InsetDrawable(ripple,dp(c,inset),dp(c,verticalInset),dp(c,inset),dp(c,verticalInset));
    }
    static void configure(ListView list){
        if(list==null)return;
        Context c=list.getContext();
        list.setBackgroundColor(Color.TRANSPARENT);list.setCacheColorHint(Color.TRANSPARENT);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));list.setDividerHeight(dp(c,6));
    }
    static void row(View row,AppearanceSettings style,boolean current){
        Context c=row.getContext();row.setBackground(card(c,style,current,16,0));
        row.setMinimumHeight(dp(c,52));row.setPadding(dp(c,28),dp(c,12),dp(c,28),dp(c,12));
    }
    private static ColorStateList checkedColors(AppearanceSettings style){
        return new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
            new int[]{style.palette.onAccent,style.palette.fg});
    }
    private static void choiceRow(CheckedTextView item,AppearanceSettings style){
        Context c=item.getContext();StateListDrawable surfaces=new StateListDrawable();
        surfaces.addState(new int[]{android.R.attr.state_checked},card(c,style,true,16,0));
        surfaces.addState(new int[]{},card(c,style,false,16,0));item.setBackground(surfaces);
        item.setTextColor(checkedColors(style));item.setCheckMarkTintList(checkedColors(style));
        item.setMinimumHeight(dp(c,54));item.setPadding(dp(c,28),dp(c,12),dp(c,28),dp(c,12));
    }
    private static final class Items extends ArrayAdapter<CharSequence> {
        final AppearanceSettings style;final int mode,current;
        Items(Context c,AppearanceSettings style,CharSequence[] labels,int mode,int current){
            super(c,android.R.layout.simple_list_item_1,labels);this.style=style;this.mode=mode;this.current=current;
        }
        @Override public View getView(int position,View converted,ViewGroup parent){
            final TextView item;
            if(mode==0){
                item=converted instanceof TextView&&!(converted instanceof CheckedTextView)?(TextView)converted:new TextView(parent.getContext());
                boolean selected=position==current;row(item,style,selected);
                item.setTextColor(selected?style.palette.onAccent:style.palette.fg);
                item.setTypeface(Typeface.DEFAULT,selected?Typeface.BOLD:Typeface.NORMAL);
            }else{
                CheckedTextView checked=converted instanceof CheckedTextView?(CheckedTextView)converted:
                    (CheckedTextView)LayoutInflater.from(parent.getContext()).inflate(mode==1?android.R.layout.simple_list_item_single_choice:android.R.layout.simple_list_item_multiple_choice,parent,false);
                choiceRow(checked,style);item=checked;
                // ListView updates the native Checkable state after binding; mirror it
                // for recycled rows, including initially selected and off-screen items.
                checked.setChecked(parent instanceof ListView&&((ListView)parent).isItemChecked(position));
            }
            item.setSingleLine(false);item.setEllipsize(null);item.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
            item.setTextSize(16);item.setText(getItem(position));return item;
        }
    }
    /** Keep AlertController's standard click/dismiss and single-choice behavior. */
    static final class Builder extends AlertDialog.Builder {
        private final AppearanceSettings style;
        private boolean styled;private int current=-1;
        Builder(Context c,AppearanceSettings style){super(c);this.style=style;}
        Builder current(int n){current=n;return this;}
        @Override public Builder setItems(CharSequence[] items,DialogInterface.OnClickListener click){
            styled=true;super.setAdapter(new Items(getContext(),style,items,0,current),click);return this;
        }
        @Override public Builder setSingleChoiceItems(CharSequence[] items,int selected,DialogInterface.OnClickListener click){
            styled=true;super.setSingleChoiceItems(new Items(getContext(),style,items,1,selected),selected,click);return this;
        }
        @Override public Builder setAdapter(ListAdapter adapter,DialogInterface.OnClickListener click){
            styled=true;super.setAdapter(adapter,click);return this;
        }
        @Override public AlertDialog create(){
            AlertDialog d=super.create();if(styled)configure(d.getListView());return d;
        }
        @Override public AlertDialog show(){AlertDialog d=create();d.show();return d;}
    }
    /** Native multi-select ListView: order is still the caller's tap order. */
    static ListView multiChoice(Context c,AppearanceSettings style,CharSequence[] labels,boolean[] checked){
        ListView list=new ListView(c);configure(list);
        resetMultiChoice(list,style,labels,checked);return list;
    }
    static void resetMultiChoice(ListView list,AppearanceSettings style,CharSequence[] labels,boolean[] checked){
        list.clearChoices();list.setAdapter(new Items(list.getContext(),style,labels,2,-1));list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        for(int i=0;i<Math.min(labels.length,checked.length);i++)if(checked[i])list.setItemChecked(i,true);
    }
    static ArrayAdapter<String> spinner(Context c,AppearanceSettings style,String[] values,Spinner spinner){
        return new ArrayAdapter<String>(c,android.R.layout.simple_spinner_item,values){
            @Override public View getDropDownView(int position,View converted,ViewGroup parent){
                TextView item=converted instanceof TextView?(TextView)converted:new TextView(parent.getContext());
                boolean current=spinner.getSelectedItemPosition()==position;
                item.setBackground(card(item.getContext(),style,current,4,3));
                item.setTextColor(current?style.palette.onAccent:style.palette.fg);
                item.setTypeface(Typeface.DEFAULT,current?Typeface.BOLD:Typeface.NORMAL);
                item.setPadding(dp(c,16),dp(c,12),dp(c,16),dp(c,12));item.setMinimumHeight(dp(c,52));
                item.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);item.setSingleLine(false);item.setEllipsize(null);
                item.setTextSize(15);item.setText(getItem(position));return item;
            }
        };
    }
}
