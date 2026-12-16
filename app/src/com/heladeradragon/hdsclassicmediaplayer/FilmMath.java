package com.heladeradragon.hdsclassicmediaplayer;

/** Tint colour and opacity are deliberately independent. */
public final class FilmMath {
    private FilmMath() {}
    static float clamp(float x,float lo,float hi) { return Math.max(lo,Math.min(x,hi)); }
    static float unit(float x) { return clamp(x,0f,1f); }
    private static double linear(double x) {
        return x<=.04045 ? x/12.92 : Math.pow((x+.055)/1.055,2.4);
    }
    private static int channel(double x) {
        x=Math.max(0,Math.min(1,x));
        return (int)Math.round(255*(x<=.0031308?12.92*x:1.055*Math.pow(x,1/2.4)-.055));
    }
    private static double[] lab(int rgb) {
        double r=linear(((rgb>>>16)&255)/255.),g=linear(((rgb>>>8)&255)/255.),b=linear((rgb&255)/255.);
        double l=Math.cbrt(.4122214708*r+.5363325363*g+.0514459929*b);
        double m=Math.cbrt(.2119034982*r+.6806995451*g+.1073969566*b);
        double s=Math.cbrt(.0883024619*r+.2817188376*g+.6299787005*b);
        return new double[]{.2104542553*l+.7936177850*m-.0040720468*s,
            1.9779984951*l-2.4285922050*m+.4505937099*s,
            .0259040371*l+.7827717662*m-.8086757660*s};
    }
    private static double[] rgb(double l,double a,double b) {
        double x=l+.3963377774*a+.2158037573*b;
        double y=l-.1055613458*a-.0638541728*b;
        double z=l-.0894841775*a-1.2914855480*b;
        x=x*x*x; y=y*y*y; z=z*z*z;
        return new double[]{4.0767416621*x-3.3077115913*y+.2309699292*z,
            -1.2684380046*x+2.6097574011*y-.3413193965*z,
            -.0041960863*x-.7034186147*y+1.7076147010*z};
    }
    private static boolean inGamut(double[] c) {
        for(double x:c) if(x<0 || x>1) return false;
        return true;
    }
    /** A13 A2-700 is L*=30; use its neutral equivalent as the OKLab L ceiling.
     * Scale lightness by 0.8 before capping, and preserve hue
     * and chroma unless minimal gamut mapping is necessary.
     */
    private static final double TINT_LIGHTNESS_CAP=Math.cbrt(Math.pow((30.+16)/116,3));
    public static int filmColor(int tint) {
        double[] v=lab(tint);

        double l=Math.min(v[0]*.8,TINT_LIGHTNESS_CAP),a=v[1],b=v[2];
        double[] c=rgb(l,a,b);
        if(!inGamut(c)) {
            double lo=0,hi=1;
            for(int i=0;i<20;i++) {
                double mid=(lo+hi)/2;
                if(inGamut(rgb(l,a*mid,b*mid)))lo=mid;else hi=mid;
            }
            c=rgb(l,a*lo,b*lo);
        }
        return 0xff000000|channel(c[0])<<16|channel(c[1])<<8|channel(c[2]);
    }
    public static double lightness(int rgb){return lab(rgb)[0];}
    private static double luma(int rgb) {
        return (.2126*((rgb>>>16)&255)+.7152*((rgb>>>8)&255)+.0722*(rgb&255))/255.;
    }
    /** Continuous spectrum. RMS brightness retains bright patches in otherwise dark art.
     * RMS sharp-minus-soft measures high frequency independently of brightness.
     * Both are normalized backdrop signals; no categories, target bands, or WCAG solver.
     */
    public static float opacity(int[] pixels,int width,int height) {
        if(width<=0||height<=0||pixels.length<width*height) throw new IllegalArgumentException("no artwork samples");
        int n=width*height;
        double[] l=new double[n];
        double brightness=0,detail=0;
        for(int i=0;i<n;i++){l[i]=luma(pixels[i]);brightness+=l[i]*l[i];}
        for(int y=0;y<height;y++)for(int x=0;x<width;x++){
            double soft=0;int k=0;
            for(int yy=Math.max(0,y-2);yy<=Math.min(height-1,y+2);yy++)
                for(int xx=Math.max(0,x-2);xx<=Math.min(width-1,x+2);xx++){
                    soft+=l[yy*width+xx];k++;
                }
            double d=l[y*width+x]-soft/k;
            detail+=d*d;
        }
        // A balanced black/white texture has a sharp-soft RMS of approximately .5.
        double b=1.1*Math.sqrt(brightness/n), f=3.5*Math.sqrt(detail/n);
        // Smooth, diminishing-return union of independent brightness and clutter.
        return (float)(.12+.88*(-Math.expm1(-b-f)));
    }
}
