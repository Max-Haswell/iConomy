package com.iCo.util.nbt;

/**
 * The {@code TAG_Byte_Array} tag.
 * @author Graham Edgecombe
 */
public final class ByteArrayTag extends Tag {

    /**
     * The value.
     */
    private final byte[] value;

    /**
     * Creates the tag.
     * @param name The name.
     * @param value The value.
     */
    public ByteArrayTag(String name, byte[] value) {
        super(name);
        this.value = value == null ? new byte[0] : value.clone();
    }

    @Override
    public byte[] getValue() {
        return value.clone();
    }

    @Override
    public String toString() {
        StringBuilder hex = new StringBuilder();
        final char[] digits = "0123456789ABCDEF".toCharArray();
        for (byte b : value) {
            // Integer.toHexString(-1) давал "ffffffff" вместо "FF".
            int unsigned = b & 0xFF;
            hex.append(digits[unsigned >>> 4]).append(digits[unsigned & 0x0F]).append(' ');
        }

        String name = getName();
        String append = "";
        if (name != null && !name.equals("")) {
            append = "(\"" + this.getName() + "\")";
        }
        return "TAG_Byte_Array" + append + ": " + hex.toString();
    }

}

