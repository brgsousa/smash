package android.graphics;

import java.awt.Font;

public class Typeface {
    public static final String SANS_SERIF = Font.DIALOG;
    public static final int BOLD = Font.BOLD;
    public static Font create(String name,int style) { return new Font(name,style,12); }
}
