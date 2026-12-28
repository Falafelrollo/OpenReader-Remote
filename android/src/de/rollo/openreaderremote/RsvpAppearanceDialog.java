package de.rollo.openreaderremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.*;
import android.content.res.ColorStateList;

/** Independent settings with the actual RSVP word view as a live preview. */
final class RsvpAppearanceDialog {
    private final Activity host;private final AppearanceSettings appearance;
    private SeekBar size,strength;private Spinner colors,focus,background;private TextView sizeLabel,strengthLabel;private RsvpWordView preview;
    RsvpAppearanceDialog(Activity host,AppearanceSettings appearance){this.host=host;this.appearance=appearance;}
    private int dp(int value){return Math.round(value*host.getResources().getDisplayMetrics().density);}
    private void add(LinearLayout parent,View child,int height,int gap){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,height<0?height:dp(height));lp.bottomMargin=dp(gap);parent.addView(child,lp);
    }
    private TextView label(String value){TextView t=new TextView(host);t.setText(value);t.setTextColor(appearance.palette.fg);t.setTextSize(14);return t;}
    private SeekBar slider(int max,int value,String description){
        SeekBar s=new SeekBar(host);s.setMax(max);s.setProgress(value);s.setContentDescription(description);
        ColorStateList color=ColorStateList.valueOf(appearance.palette.accent);s.setThumbTintList(color);s.setProgressTintList(color);return s;
    }
    private Spinner choices(String[] values,int selection,String description){
        Spinner spinner=new Spinner(host);ArrayAdapter<String> a=new ArrayAdapter<>(host,android.R.layout.simple_spinner_item,values);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);spinner.setAdapter(a);spinner.setSelection(selection);spinner.setContentDescription(description);return spinner;
    }
    private RsvpStyle selected(){return new RsvpStyle(RsvpStyle.MIN_SIZE+size.getProgress(),colors.getSelectedItemPosition(),strength.getProgress(),focus.getSelectedItemPosition(),background.getSelectedItemPosition());}
    private void refresh(){
        RsvpStyle s=selected();sizeLabel.setText("RSVP text size: "+s.size+" sp");strengthLabel.setText("RSVP text intensity: "+s.strength+"%");preview.style(s);
    }
    void show(){
        RsvpStyle original=RsvpAppearance.load(host,appearance);
        LinearLayout form=new LinearLayout(host);form.setOrientation(1);form.setPadding(dp(20),dp(10),dp(20),dp(12));
        ScrollView scroll=new ScrollView(host);scroll.addView(form);
        add(form,label("These settings only affect silent RSVP reading."),-2,12);
        preview=new RsvpWordView(host,appearance,original);preview.word("lantern");add(form,preview,126,12);
        add(form,label("Word background"),-2,4);background=choices(RsvpStyle.BACKGROUNDS,original.background,"RSVP word background");add(form,background,-2,10);
        add(form,label("RSVP text color"),-2,4);colors=choices(RsvpStyle.TEXT_COLORS,original.color,"RSVP text color");add(form,colors,-2,10);
        add(form,label("Focus letter color"),-2,4);focus=choices(RsvpStyle.FOCUS_COLORS,original.focus,"RSVP focus letter color");add(form,focus,-2,10);
        sizeLabel=label("");add(form,sizeLabel,-2,2);size=slider(RsvpStyle.MAX_SIZE-RsvpStyle.MIN_SIZE,original.size-RsvpStyle.MIN_SIZE,"RSVP text size");add(form,size,40,8);
        strengthLabel=label("");add(form,strengthLabel,-2,2);strength=slider(100,original.strength,"RSVP text intensity");add(form,strength,40,4);
        AdapterView.OnItemSelectedListener listen=new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int i,long id){refresh();}public void onNothingSelected(AdapterView<?> p){}};
        colors.setOnItemSelectedListener(listen);focus.setOnItemSelectedListener(listen);background.setOnItemSelectedListener(listen);
        SeekBar.OnSeekBarChangeListener changed=new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int progress,boolean user){refresh();}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}};
        size.setOnSeekBarChangeListener(changed);strength.setOnSeekBarChangeListener(changed);refresh();
        AlertDialog d=new AlertDialog.Builder(host).setTitle("RSVP text appearance").setView(scroll).setPositiveButton("Apply",(v,w)->RsvpAppearance.save(host,selected())).setNeutralButton("Default",null).setNegativeButton("Cancel",null).create();
        d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(w->{RsvpStyle def=RsvpStyle.defaults();size.setProgress(def.size-RsvpStyle.MIN_SIZE);colors.setSelection(def.color);focus.setSelection(def.focus);background.setSelection(def.background);strength.setProgress(def.strength);refresh();}));d.show();
    }
}
