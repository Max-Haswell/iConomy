import com.iCo.util.nbt.ByteTag;
import com.iCo.util.nbt.CompoundTag;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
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

        System.out.println("NBT round-trip OK: Forge-теги и NBT предметов сохранены");
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }
}
