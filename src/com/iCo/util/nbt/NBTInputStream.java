package com.iCo.util.nbt;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * This class reads NBT, or Named Binary Tag streams, and produces an object
 * graph of subclasses of the {@link Tag} object.
 * <p />
 * The NBT format was created by Markus Persson, and the specification may
 * be found at <a href="http://www.minecraft.net/docs/NBT.txt">
 * http://www.minecraft.net/docs/NBT.txt</a>.
 * @author Graham Edgecombe
 */
public final class NBTInputStream implements Closeable {

    /** Защита от битых/поддельных .dat: без лимитов чтение уходило в OOM или StackOverflowError. */
    private static final int MAX_DEPTH = 512;
    private static final int MAX_ARRAY_LENGTH = 1 << 24;
    // Дополнительные совокупные лимиты: много небольших тегов и массивов
    // по отдельности могут укладываться в MAX_ARRAY_LENGTH, но исчерпать память.
    private static final int MAX_TAGS = 1 << 18;
    private static final long MAX_ALLOCATION_BYTES = 64L * 1024L * 1024L;
    private int tagCount = 0;
    private long allocatedBytes = 0;

    /**
     * The data input stream.
     */
    private final DataInputStream is;

    /**
     * Creates a new {@link NBTInputStream}, which will source its data
     * from the specified input stream. This assumes the stream is compressed.
     * @param is The input stream.
     * @throws IOException if an I/O error occurs.
     */
    public NBTInputStream(InputStream is) throws IOException {
        this(is, true);
    }

    /**
     * Creates a new {@link NBTInputStream}, which sources its data from the
     * specified input stream. A flag must be passed which indicates if the
     * stream is compressed with GZIP or not.
     * @param is The input stream.
     * @param compressed A flag indicating if the stream is compressed.
     * @throws IOException if an I/O error occurs.
     */
    public NBTInputStream(InputStream is, boolean compressed) throws IOException {
        this.is = new DataInputStream(compressed ? new GZIPInputStream(is) : is);
    }

    /**
     * Reads an NBT {@link Tag} from the stream.
     * @return The tag that was read.
     * @throws IOException if an I/O error occurs.
     */
    public Tag readTag() throws IOException {
        return readTag(0);
    }

    /**
     * Reads an NBT {@link Tag} from the stream.
     * @param depth The depth of this tag.
     * @return The tag that was read.
     * @throws IOException if an I/O error occurs.
     */
    private Tag readTag(int depth) throws IOException {
        if (depth > MAX_DEPTH)
            throw new IOException("NBT nesting is too deep: " + depth);

        int type = is.readByte() & 0xFF;

        String name;
        if (type != NBTConstants.TYPE_END) {
            int nameLength = checkedLength(is.readShort() & 0xFFFF);
            reserveAllocation(nameLength);
            byte[] nameBytes = new byte[nameLength];
            is.readFully(nameBytes);
            name = new String(nameBytes, NBTConstants.CHARSET);
        } else {
            name = "";
        }

        return readTagPayload(type, name, depth);
    }

    /**
     * Reads the payload of a {@link Tag}, given the name and type.
     * @param type The type.
     * @param name The name.
     * @param depth The depth.
     * @return The tag.
     * @throws IOException if an I/O error occurs.
     */
    @SuppressWarnings("unchecked")
    private Tag readTagPayload(int type, String name, int depth) throws IOException {
        // readTag() проверяет глубину только для вложенных TAG_Compound;
        // цепочка TAG_List рекурсирует здесь и уходила в StackOverflowError
        // на повреждённом players/*.dat.
        if (depth > MAX_DEPTH)
            throw new IOException("NBT nesting is too deep: " + depth);

        if(++tagCount > MAX_TAGS)
            throw new IOException("Too many NBT tags: " + tagCount);

        switch (type) {
        case NBTConstants.TYPE_END:
            if (depth == 0) {
                throw new IOException("TAG_End found without a TAG_Compound/TAG_List tag preceding it.");
            } else {
                return new EndTag();
            }

        case NBTConstants.TYPE_BYTE:
            return new ByteTag(name, is.readByte());

        case NBTConstants.TYPE_SHORT:
            return new ShortTag(name, is.readShort());

        case NBTConstants.TYPE_INT:
            return new IntTag(name, is.readInt());

        case NBTConstants.TYPE_LONG:
            return new LongTag(name, is.readLong());

        case NBTConstants.TYPE_FLOAT:
            return new FloatTag(name, is.readFloat());

        case NBTConstants.TYPE_DOUBLE:
            return new DoubleTag(name, is.readDouble());

        case NBTConstants.TYPE_BYTE_ARRAY:
            int length = checkedLength(is.readInt());
            reserveAllocation(length);
            byte[] bytes = new byte[length];
            is.readFully(bytes);
            return new ByteArrayTag(name, bytes);

        case NBTConstants.TYPE_STRING:
            // Длина строки беззнаковая: знаковый short давал NegativeArraySizeException.
            length = checkedLength(is.readShort() & 0xFFFF);
            reserveAllocation(length);
            bytes = new byte[length];
            is.readFully(bytes);
            return new StringTag(name, new String(bytes, NBTConstants.CHARSET));

        case NBTConstants.TYPE_INT_ARRAY:
            int intLength = checkedLength(is.readInt());
            reserveAllocation((long) intLength * 4L);
            int[] ints = new int[intLength];
            for (int i = 0; i < intLength; i++)
                ints[i] = is.readInt();
            return new IntArrayTag(name, ints);

        case NBTConstants.TYPE_LONG_ARRAY:
            int longLength = checkedLength(is.readInt());
            reserveAllocation((long) longLength * 8L);
            long[] longs = new long[longLength];
            for (int i = 0; i < longLength; i++)
                longs[i] = is.readLong();
            return new LongArrayTag(name, longs);

        case NBTConstants.TYPE_LIST:
            int childType = is.readByte() & 0xFF;
            length = checkedLength(is.readInt());
            if(length > MAX_TAGS - tagCount)
                throw new IOException("Too many NBT list elements: " + length);

            Class<? extends Tag> clazz;
            try {
                clazz = NBTUtils.getTypeClass(childType);
            } catch (IllegalArgumentException ex) {
                // Неизвестный тип тега не должен вылетать unchecked-исключением
                // из чтения файла игрока.
                throw new IOException("Unknown NBT list type: " + childType, ex);
            }
            List<Tag> tagList = new ArrayList<Tag>();
            for (int i = 0; i < length; i++) {
                Tag tag = readTagPayload(childType, "", depth + 1);
                if (tag instanceof EndTag) {
                    throw new IOException("TAG_End not permitted in a list.");
                } else if (!clazz.isInstance(tag)) {
                    throw new IOException("Mixed tag types within a list.");
                }
                tagList.add(tag);
            }

            return new ListTag(name, clazz, tagList);

        case NBTConstants.TYPE_COMPOUND:
            Map<String, Tag> tagMap = new LinkedHashMap<String, Tag>();
            while (true) {
                Tag tag = readTag(depth + 1);
                if(tag instanceof EndTag) {
                    break;
                } else {
                    if(tagMap.containsKey(tag.getName()))
                        throw new IOException("Duplicate NBT compound key: " + tag.getName());
                    tagMap.put(tag.getName(), tag);
                }
            }

            return new CompoundTag(name, tagMap);

        default:
            throw new IOException("Invalid tag type: " + type + ".");
        }
    }

    private void reserveAllocation(long bytes) throws IOException {
        if(bytes < 0 || bytes > MAX_ALLOCATION_BYTES - allocatedBytes)
            throw new IOException("NBT allocation budget exceeded");
        allocatedBytes += bytes;
    }

    private static int checkedLength(int length) throws IOException {
        if (length < 0 || length > MAX_ARRAY_LENGTH)
            throw new IOException("Invalid NBT payload length: " + length);
        return length;
    }

    @Override
    public void close() throws IOException {
        is.close();
    }

}

