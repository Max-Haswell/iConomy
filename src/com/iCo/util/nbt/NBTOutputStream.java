package com.iCo.util.nbt;

import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.zip.GZIPOutputStream;

/**
 * This class writes NBT, or Named Binary Tag, {@link Tag} objects to an
 * underlying {@link OutputStream}.
 * <p />
 * The NBT format was created by Markus Persson, and the specification may
 * be found at <a href="http://www.minecraft.net/docs/NBT.txt">
 * http://www.minecraft.net/docs/NBT.txt</a>.
 * @author Graham Edgecombe
 */
public final class NBTOutputStream implements Closeable {

    /**
     * The output stream.
     */
    private final DataOutputStream os;

    /**
     * Creates a new {@link NBTOutputStream}, which will write data to the
     * specified underlying output stream. This assumes the output stream
     * should be compressed with GZIP.
     * @param os The output stream.
     * @throws IOException if an I/O error occurs.
     */
    public NBTOutputStream(OutputStream os) throws IOException {
        this(os, true);
    }

    /**
     * Creates a new {@link NBTOutputStream}, which will write data to the
     * specified underlying output stream. A flag indicates if the output
     * should be compressed with GZIP or not.
     * @param os The output stream.
     * @param boolean A flag that indicates if the output should be compressed.
     * @throws IOException if an I/O error occurs.
     */
    public NBTOutputStream(OutputStream os, boolean compressed) throws IOException {
        this.os = new DataOutputStream(compressed ? new GZIPOutputStream(os) : os);
    }

    /**
     * Writes a tag.
     * @param tag The tag to write.
     * @throws IOException if an I/O error occurs.
     */
    public void writeTag(Tag tag) throws IOException {
        int type;
        try {
            type = NBTUtils.getTypeCode(tag.getClass());
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid NBT tag class: " + tag.getClass(), ex);
        }
        // Проверяем ДО записи: иначе в поток уже попали тип и имя тега.
        if (type == NBTConstants.TYPE_END)
            throw new IOException("Named TAG_End not permitted.");
        String name = tag.getName();
        if(name == null)
            name = "";
        byte[] nameBytes = name.getBytes(NBTConstants.CHARSET);
        if(nameBytes.length > 0xFFFF)
            throw new IOException("NBT tag name is too long: " + nameBytes.length + " bytes");

        os.writeByte(type);
        os.writeShort(nameBytes.length);
        os.write(nameBytes);

        writeTagPayload(tag);
    }

    /**
     * Writes tag payload.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    private void writeTagPayload(Tag tag) throws IOException {
        int type = NBTUtils.getTypeCode(tag.getClass());
        switch (type) {
        case NBTConstants.TYPE_END:
            writeEndTagPayload((EndTag) tag);
            break;

        case NBTConstants.TYPE_BYTE:
            writeByteTagPayload((ByteTag) tag);
            break;

        case NBTConstants.TYPE_SHORT:
            writeShortTagPayload((ShortTag) tag);
            break;

        case NBTConstants.TYPE_INT:
            writeIntTagPayload((IntTag) tag);
            break;

        case NBTConstants.TYPE_LONG:
            writeLongTagPayload((LongTag) tag);
            break;

        case NBTConstants.TYPE_FLOAT:
            writeFloatTagPayload((FloatTag) tag);
            break;

        case NBTConstants.TYPE_DOUBLE:
            writeDoubleTagPayload((DoubleTag) tag);
            break;

        case NBTConstants.TYPE_BYTE_ARRAY:
            writeByteArrayTagPayload((ByteArrayTag) tag);
            break;

        case NBTConstants.TYPE_STRING:
            writeStringTagPayload((StringTag) tag);
            break;

        case NBTConstants.TYPE_INT_ARRAY:
            writeIntArrayTagPayload((IntArrayTag) tag);
            break;

        case NBTConstants.TYPE_LONG_ARRAY:
            writeLongArrayTagPayload((LongArrayTag) tag);
            break;

        case NBTConstants.TYPE_LIST:
            writeListTagPayload((ListTag<?>) tag);
            break;

        case NBTConstants.TYPE_COMPOUND:
            writeCompoundTagPayload((CompoundTag) tag);
            break;

        default:
            throw new IOException("Invalid tag type: " + type + ".");
        }
    }

    /**
     * Writes a {@code TAG_Byte} tag.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    private void writeByteTagPayload(ByteTag tag) throws IOException {
        os.writeByte(tag.getValue());
    }

    /**
     * Writes a {@code TAG_Byte_Array} tag.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    private void writeByteArrayTagPayload(ByteArrayTag tag) throws IOException {
        byte[] bytes = tag.getValue();
        os.writeInt(bytes.length);
        os.write(bytes);
    }

    /** Writes a {@code TAG_Int_Array} tag. */
    private void writeIntArrayTagPayload(IntArrayTag tag) throws IOException {
        int[] ints = tag.getValue();
        os.writeInt(ints.length);
        for (int value : ints)
            os.writeInt(value);
    }

    /** Writes a {@code TAG_Long_Array} tag. */
    private void writeLongArrayTagPayload(LongArrayTag tag) throws IOException {
        long[] longs = tag.getValue();
        os.writeInt(longs.length);
        for (long value : longs)
            os.writeLong(value);
    }

    /**
     * Writes a {@code TAG_Compound} tag.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    private void writeCompoundTagPayload(CompoundTag tag) throws IOException {
        for (Tag childTag : tag.getValue().values()) {
            writeTag(childTag);
        }
        os.writeByte((byte) 0); // end tag - better way?
    }

    /**
     * Writes a {@code TAG_List} tag.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    @SuppressWarnings("unchecked")
    private void writeListTagPayload(ListTag<?> tag) throws IOException {
        Class<? extends Tag> clazz = tag.getType();
        List<Tag> tags = (List<Tag>) tag.getValue();
        int size = tags.size();

        if(clazz == null)
            throw new IOException("TAG_List has no element type");

        int childType;
        try {
            childType = NBTUtils.getTypeCode(clazz);
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid TAG_List element type: " + clazz, ex);
        }
        if(childType == NBTConstants.TYPE_END && size != 0)
            throw new IOException("TAG_End not permitted in a non-empty list");
        os.writeByte(childType);
        os.writeInt(size);
        for (int i = 0; i < size; i++) {
            Tag child = tags.get(i);
            // Иначе объявленный тип списка и реальный payload расходятся и
            // players/*.dat становится нечитаемым.
            if(!clazz.isInstance(child))
                throw new IOException("TAG_List element does not match declared type");
            writeTagPayload(child);
        }
    }

    /**
     * Writes a {@code TAG_String} tag.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    private void writeStringTagPayload(StringTag tag) throws IOException {
        byte[] bytes = tag.getValue().getBytes(NBTConstants.CHARSET);
        // Длина строки в NBT — беззнаковый short. writeShort() молча
        // переполняется и превращает файл игрока в нечитаемую структуру.
        if(bytes.length > 0xFFFF)
            throw new IOException("NBT string is too long: " + bytes.length + " bytes");

        os.writeShort(bytes.length);
        os.write(bytes);
    }

    /**
     * Writes a {@code TAG_Double} tag.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    private void writeDoubleTagPayload(DoubleTag tag) throws IOException {
        os.writeDouble(tag.getValue());
    }

    /**
     * Writes a {@code TAG_Float} tag.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    private void writeFloatTagPayload(FloatTag tag) throws IOException {
        os.writeFloat(tag.getValue());
    }

    /**
     * Writes a {@code TAG_Long} tag.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    private void writeLongTagPayload(LongTag tag) throws IOException {
        os.writeLong(tag.getValue());
    }

    /**
     * Writes a {@code TAG_Int} tag.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    private void writeIntTagPayload(IntTag tag) throws IOException {
        os.writeInt(tag.getValue());
    }

    /**
     * Writes a {@code TAG_Short} tag.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    private void writeShortTagPayload(ShortTag tag) throws IOException {
        os.writeShort(tag.getValue());
    }

    /**
     * Writes a {@code TAG_Empty} tag.
     * @param tag The tag.
     * @throws IOException if an I/O error occurs.
     */
    private void writeEndTagPayload(EndTag tag) {
        /* empty */
    }

    @Override
    public void close() throws IOException {
        os.close();
    }

}

