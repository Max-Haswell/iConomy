import com.iCo.util.nbt.ByteArrayTag;
import com.iCo.util.nbt.ByteTag;
import com.iCo.util.nbt.CompoundTag;
import com.iCo.util.nbt.EndTag;
import com.iCo.util.nbt.IntArrayTag;
import com.iCo.util.nbt.ListTag;
import com.iCo.util.nbt.LongArrayTag;
import com.iCo.util.nbt.NBTInputStream;
import com.iCo.util.nbt.NBTOutputStream;
import com.iCo.util.nbt.ShortTag;
import com.iCo.util.nbt.StringTag;
import com.iCo.util.nbt.Tag;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Проверка, что NBT-библиотека iConomy читает и перезаписывает файл игрока
 * HaswellCore (Minecraft 1.7.10 + Forge) без потери данных.
 *
 * <p>Запускается в CI: {@code javac -cp target/classes ... && java ...}.
 * В JAR плагина не входит (лежит вне sourceDirectory).</p>
 */
public final class NBTSelfTest {

    public static void main(String[] args) throws Exception {
        // Предмет мода: числовой id, слот брони (100), вложенный NBT с названием.
        Map<String, Tag> itemNbt = new HashMap<String, Tag>();
        itemNbt.put("CustomName", new StringTag("CustomName", "Молот"));

        Map<String, Tag> item = new HashMap<String, Tag>();
        item.put("id", new ShortTag("id", (short) 266));
        item.put("Count", new ByteTag("Count", (byte) 5));
        item.put("Slot", new ByteTag("Slot", (byte) 100));
        item.put("Damage", new ShortTag("Damage", (short) 0));
        item.put("tag", new CompoundTag("tag", itemNbt));

        List<CompoundTag> inventory = new ArrayList<CompoundTag>();
        inventory.add(new CompoundTag("", item));

        Map<String, Tag> root = new HashMap<String, Tag>();
        root.put("Inventory", new ListTag("Inventory", CompoundTag.class, inventory));
        root.put("ForgeData", new IntArrayTag("ForgeData", new int[] { 1, 2, 3 }));
        root.put("ModCaps", new LongArrayTag("ModCaps", new long[] { 4L, 5L }));
        root.put("Air", new ShortTag("Air", (short) 300));

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        NBTOutputStream out = new NBTOutputStream(buffer);
        out.writeTag(new CompoundTag("", root));
        out.close();

        NBTInputStream in = new NBTInputStream(new ByteArrayInputStream(buffer.toByteArray()));
        Tag parsed = in.readTag();
        in.close();

        CompoundTag copy = (CompoundTag) parsed;
        check(copy.getValue().get("ForgeData") instanceof IntArrayTag, "TAG_Int_Array потерян");
        check(Arrays.equals(new int[] { 1, 2, 3 },
                ((IntArrayTag) copy.getValue().get("ForgeData")).getValue()), "значения int[] изменились");
        check(copy.getValue().get("ModCaps") instanceof LongArrayTag, "TAG_Long_Array потерян");
        check(((ShortTag) copy.getValue().get("Air")).getValue() == 300, "корневой тег потерян");

        ListTag list = (ListTag) copy.getValue().get("Inventory");
        CompoundTag savedItem = (CompoundTag) list.getValue().get(0);
        CompoundTag savedNbt = (CompoundTag) savedItem.getValue().get("tag");
        check("Молот".equals(((StringTag) savedNbt.getValue().get("CustomName")).getValue()),
                "вложенный NBT предмета потерян");
        check(((ByteTag) savedItem.getValue().get("Slot")).getValue() == 100,
                "слот брони потерян");

        // Битый players/*.dat должен приводить к IOException, а не к
        // NegativeArraySizeException / OutOfMemoryError на главном потоке ядра.
        expectIOException(new byte[] { 7, 0, 0, -1, -1, -1, -1 },
                "отрицательная длина TAG_Byte_Array");
        expectIOException(new byte[] { 7, 0, 0, 127, -1, -1, -1 },
                "огромная длина TAG_Byte_Array");
        expectIOException(new byte[] { 8, 0, 0, -128, 0 },
                "знаковая длина TAG_String");
        expectIOException(new byte[] { 99, 0, 0 },
                "неизвестный тип тега");
        expectWriteIOException(new StringTag("TooLong", repeat('x', 0x10000)),
                "строка длиннее unsigned short");
        expectWriteIOException(new ListTag("Bad", ByteTag.class,
                Arrays.<Tag>asList((Tag) new StringTag("", "x"))),
                "несовпадение объявленного типа TAG_List");
        expectWriteIOException(new EndTag(),
                "именованный TAG_End до записи байтов");
        expectWriteIOException(new Tag("Unknown") {
            @Override
            public Object getValue() {
                return null;
            }
        }, "неизвестный класс тега");
        expectWriteIOException(new ListTag("BadType", Tag.class,
                Arrays.<Tag>asList((Tag) new ByteTag("", (byte) 1))),
                "неверный тип элементов TAG_List");

        check(new ByteArrayTag("B", new byte[] { (byte) -1, 0x0F })
                .toString().contains("FF 0F"), "отрицательный байт напечатан как ffffffff");

        // Шестой аудит: массивы не отдают живую ссылку, null-строка безопасна.
        byte[] sourceBytes = new byte[] { 1, 2 };
        ByteArrayTag bytes = new ByteArrayTag("B", sourceBytes);
        sourceBytes[0] = 9;
        bytes.getValue()[1] = 9;
        check(bytes.getValue()[0] == 1 && bytes.getValue()[1] == 2,
                "ByteArrayTag хранит живую ссылку на массив");
        int[] sourceInts = new int[] { 1, 2 };
        IntArrayTag ints = new IntArrayTag("I", sourceInts);
        sourceInts[0] = 9;
        ints.getValue()[1] = 9;
        check(ints.getValue()[0] == 1 && ints.getValue()[1] == 2,
                "IntArrayTag хранит живую ссылку на массив");
        long[] sourceLongs = new long[] { 1L, 2L };
        LongArrayTag longs = new LongArrayTag("L", sourceLongs);
        sourceLongs[0] = 9L;
        longs.getValue()[1] = 9L;
        check(longs.getValue()[0] == 1L && longs.getValue()[1] == 2L,
                "LongArrayTag хранит живую ссылку на массив");
        check("".equals(new StringTag("S", null).getValue()),
                "null-значение TAG_String не нормализовано");
        check(!new ByteArrayTag("B", new byte[] { (byte) -1 })
                .toString().contains("FFFFFFFF"), "шестнадцатеричный вывод знаковый");

        ByteArrayOutputStream nullNameBuffer = new ByteArrayOutputStream();
        NBTOutputStream nullNameOut = new NBTOutputStream(nullNameBuffer, false);
        nullNameOut.writeTag(new StringTag(null, "x"));
        nullNameOut.close();
        NBTInputStream nullNameIn = new NBTInputStream(
                new ByteArrayInputStream(nullNameBuffer.toByteArray()), false);
        Tag nullNameTag = nullNameIn.readTag();
        nullNameIn.close();
        check("".equals(nullNameTag.getName()), "null-имя тега не нормализовано");
        check("x".equals(((StringTag) nullNameTag).getValue()), "значение тега потеряно");

        // Порядок тегов Forge и защитные копии коллекций (пятый аудит).
        Map<String, Tag> ordered = new LinkedHashMap<String, Tag>();
        ordered.put("z", new ByteTag("z", (byte) 1));
        ordered.put("a", new ByteTag("a", (byte) 2));
        ordered.put("m", new ByteTag("m", (byte) 3));
        CompoundTag orderedTag = new CompoundTag("", ordered);
        ordered.put("late", new ByteTag("late", (byte) 4));
        check(orderedTag.getValue().size() == 3,
                "CompoundTag хранит живую ссылку на исходную карту");

        List<Tag> mutable = new ArrayList<Tag>();
        mutable.add(new ByteTag("", (byte) 1));
        ListTag<Tag> copiedList = new ListTag<Tag>("L", Tag.class, mutable);
        mutable.add(new ByteTag("", (byte) 2));
        check(copiedList.getValue().size() == 1,
                "ListTag хранит живую ссылку на исходный список");

        ByteArrayOutputStream orderBuffer = new ByteArrayOutputStream();
        NBTOutputStream orderOut = new NBTOutputStream(orderBuffer, false);
        orderOut.writeTag(orderedTag);
        orderOut.close();
        NBTInputStream orderIn = new NBTInputStream(
                new ByteArrayInputStream(orderBuffer.toByteArray()), false);
        CompoundTag restoredOrder = (CompoundTag) orderIn.readTag();
        orderIn.close();
        check(new ArrayList<String>(restoredOrder.getValue().keySet())
                .equals(Arrays.asList("z", "a", "m")), "порядок NBT-тегов перемешан");

        System.out.println("NBT round-trip OK: Forge-теги, null-имена/значения, порядок тегов, защитные копии массивов, TAG_End, неизвестные типы, беззнаковый hex и битые данные проверены");
    }

    private static void expectWriteIOException(Tag tag, String message) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        NBTOutputStream out = new NBTOutputStream(buffer);
        try {
            out.writeTag(tag);
            throw new AssertionError("Слишком длинный NBT-тег принят без ошибки: " + message);
        } catch (IOException expected) {
            // Корректное поведение: запись отклонена до повреждения файла.
        } finally {
            out.close();
        }
    }

    private static String repeat(char value, int count) {
        StringBuilder builder = new StringBuilder(count);
        for (int i = 0; i < count; i++)
            builder.append(value);
        return builder.toString();
    }

    private static void expectIOException(byte[] payload, String message) throws Exception {
        NBTInputStream in = new NBTInputStream(new ByteArrayInputStream(payload), false);
        try {
            in.readTag();
            throw new AssertionError("Битые NBT приняты без ошибки: " + message);
        } catch (IOException expected) {
            // Корректное поведение: файл отклонён, сервер не упал.
        } finally {
            in.close();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }
}
