package de.rollo.openreaderremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.*;
import android.view.View;
import android.graphics.Typeface;
import java.util.function.Consumer;

/** Preview changes locally and commit only when Apply is pressed. */
final class AppearanceDialog {
    private final Activity host;
    private final AppearanceSettings original;
    private final Consumer<AppearanceSettings> apply;
    private Spinner themes,shape;
    private SeekBar size;
    private TextView sizeLabel,previewHeading,previewText,previewHighlight;
    private LinearLayout preview;
    AppearanceDialog(Activity host,AppearanceSettings original,Consumer<AppearanceSettings> apply){this.host=host;this.original=original;this.apply=apply;}
    private int dp(float v){return (int)(host.getResources().getDisplayMetrics().density*v+0.5f);}
    private TextView label(String value,int sp,boolean bold){TextView t=new TextView(host);t.setText(value);t.setTextSize(sp);t.setTextColor(original.palette.fg);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private void add(LinearLayout root,View view,int gap){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(gap);root.addView(view,lp);}
    private Spinner choices(String[] values){
        Spinner s=new Spinner(host);ArrayAdapter<String> a=new ArrayAdapter<>(host,android.R.layout.simple_spinner_item,values);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);return s;
    }
    private AppearanceSettings selected(){return new AppearanceSettings(AppearancePalette.ALL[Math.max(0,themes.getSelectedItemPosition())],shape.getSelectedItemPosition()==1,16+size.getProgress());}
    private void refresh(){
        AppearanceSettings next=selected();AppearancePalette p=next.palette;
        sizeLabel.setText("Reading text size: "+next.readingSize+" sp");
        preview.setBackground(next.box(host,p.bg,14));previewHeading.setTextColor(p.accent);
        previewText.setTextSize(next.readingSize);previewText.setTextColor(p.fg);previewText.setBackground(next.box(host,p.panel,14));
        previewHighlight.setTextSize(next.readingSize);previewHighlight.setTextColor(p.onAccent);previewHighlight.setBackground(next.box(host,p.accent,14));
    }
    void show(){
        LinearLayout form=new LinearLayout(host);form.setOrientation(1);form.setPadding(dp(20),dp(8),dp(20),dp(12));
        ScrollView scroll=new ScrollView(host);scroll.addView(form);
        add(form,label("Color theme",14,true),4);String[] names=new String[AppearancePalette.ALL.length];for(int i=0;i<names.length;i++)names[i]=AppearancePalette.ALL[i].label;
        themes=choices(names);themes.setSelection(AppearancePalette.index(original.palette.key));themes.setContentDescription("Color theme");add(form,themes,12);
        add(form,label("Control and card corners",14,true),4);shape=choices(new String[]{"Rounded","Subtle"});shape.setSelection(original.compact?1:0);shape.setContentDescription("Control and card corners");add(form,shape,12);
        sizeLabel=label("",14,true);add(form,sizeLabel,3);size=new SeekBar(host);size.setMax(12);size.setProgress(original.readingSize-16);size.setContentDescription("Read along text size");add(form,size,10);
        preview=new LinearLayout(host);preview.setOrientation(1);preview.setPadding(dp(10),dp(10),dp(10),dp(10));
        previewHeading=label("READ ALONG PREVIEW",12,true);add(preview,previewHeading,6);
        previewText=label("The lantern illuminated the quiet path.",19,false);previewText.setPadding(dp(10),dp(8),dp(10),dp(8));add(preview,previewText,4);
        previewHighlight=label("This is the current sentence.",19,false);previewHighlight.setPadding(dp(10),dp(8),dp(10),dp(8));add(preview,previewHighlight,0);add(form,preview,0);
        AdapterView.OnItemSelectedListener listen=new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> parent,View view,int position,long id){refresh();}public void onNothingSelected(AdapterView<?> parent){}};
        themes.setOnItemSelectedListener(listen);shape.setOnItemSelectedListener(listen);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int progress,boolean user){refresh();}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}});
        refresh();
        AlertDialog d=new AlertDialog.Builder(host).setTitle("Appearance").setView(scroll).setPositiveButton("Apply",(v,w)->apply.accept(selected())).setNeutralButton("Default",null).setNegativeButton("Cancel",null).create();
        d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(w->{themes.setSelection(0);shape.setSelection(0);size.setProgress(3);refresh();}));d.show();
    }
}
