package de.rollo.openreaderremote;
public class FloatingReaderPolicyTest {
    private static void yes(boolean value,String what){if(!value)throw new AssertionError(what);}
    public static void main(String[] args){
        for(int i=0;i<64;i++){
            boolean wanted=(i&1)!=0,foreground=(i&2)!=0,screen=(i&4)!=0,locked=(i&8)!=0,book=(i&16)!=0,finished=(i&32)!=0;
            yes(FloatingReaderPolicy.visible(wanted,foreground,screen,locked,book,finished)==(i==21),"visibility "+i);
        }
        yes(FloatingReaderPolicy.opacity(-9)==35,"minimum");
        yes(FloatingReaderPolicy.opacity(200)==100,"maximum");
        yes(FloatingReaderPolicy.background(0xff112233,100)==0xff112233,"opaque");
        yes(FloatingReaderPolicy.background(0xff112233,50)==0x80112233,"translucent");
        yes(FloatingReaderPolicy.clamp(-20,300,100)==0,"left/top");
        yes(FloatingReaderPolicy.clamp(250,300,100)==200,"right/bottom");
        yes(FloatingReaderPolicy.clamp(15,100,200)==0,"small display");
        yes(!FloatingReaderPolicy.isDrag(2,2,8),"hold");
        yes(FloatingReaderPolicy.isDrag(7,7,8),"drag cancels hold");
        System.out.println("Floating reader policy tests passed");
    }
}
