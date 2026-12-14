package com.iCo.IO.mini;

public class Dict {
    // Main
    public static final String SPACER = " ";
    public static final String ARGUMENT_SPLIT = ":";

    // Variables
    public static final String SPACE_SPLIT = "}+{";
    public static final String ARRAY_SPLIT = ",";

    /** Пробел в ключе/значении строки файла кодируется этой последовательностью. */
    public static String encodeSpaces(String data) {
        return data == null ? "" : data.trim().replace(" ", SPACE_SPLIT);
    }

    public static String decodeSpaces(String data) {
        return data == null ? null : data.replace(SPACE_SPLIT, " ").trim();
    }
}
