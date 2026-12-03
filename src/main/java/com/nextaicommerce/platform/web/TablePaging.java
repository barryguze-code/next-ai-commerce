package com.nextaicommerce.platform.web;

/** Shared limits for interactive tables; exports traverse bounded pages separately. */
public final class TablePaging {
    public static final String DEFAULT_PARAMETER = "25";
    private TablePaging() {}
    public static int size(int requested) {
        return requested == 50 || requested == 100 ? requested : 25;
    }
    /** Explicit URLs are authoritative; a supported browser preference supplies only the default. */
    public static int preferred(int requested,boolean explicit,String saved) {
        if(explicit)return size(requested);
        try {int value=Integer.parseInt(saved);if(value==25||value==50||value==100)return value;}
        catch(NumberFormatException ignored) {}
        return size(requested);
    }
}
