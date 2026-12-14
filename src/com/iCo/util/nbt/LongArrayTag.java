package com.iCo.util.nbt;

/**
 * The {@code TAG_Long_Array} tag (type 12).
 *
 * <p>Not used by vanilla 1.7.10, but kept here so that a newer/modded NBT tag
 * never turns a player-data read into an unchecked exception.</p>
 */
public final class LongArrayTag extends Tag {

    private final long[] value;

    public LongArrayTag(String name, long[] value) {
        super(name);
        this.value = value == null ? new long[0] : value.clone();
    }

    @Override
    public long[] getValue() {
        return value.clone();
    }

    @Override
    public String toString() {
        String name = getName();
        String append = (name != null && !name.equals("")) ? "(\"" + name + "\")" : "";
        return "TAG_Long_Array" + append + ": " + value.length + " longs";
    }
}
