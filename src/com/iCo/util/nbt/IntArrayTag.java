package com.iCo.util.nbt;

/**
 * The {@code TAG_Int_Array} tag (type 11).
 *
 * <p>Added for Minecraft/Forge 1.7.10 player data: the vendored NBT library
 * originally knew only types 0..10, so any int-array tag written by Forge or
 * a mod made reading {@code players/*.dat} fail. We must be able to read and
 * write these tags unchanged to avoid corrupting player files.</p>
 */
public final class IntArrayTag extends Tag {

    private final int[] value;

    public IntArrayTag(String name, int[] value) {
        super(name);
        this.value = value == null ? new int[0] : value.clone();
    }

    @Override
    public int[] getValue() {
        return value.clone();
    }

    @Override
    public String toString() {
        String name = getName();
        String append = (name != null && !name.equals("")) ? "(\"" + name + "\")" : "";
        return "TAG_Int_Array" + append + ": " + value.length + " ints";
    }
}
