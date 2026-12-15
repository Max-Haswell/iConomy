package com.iCo.IO;

import com.iCo.Constants;
import com.iCo.iConomy;
import com.iCo.util.Common;
import com.iCo.util.nbt.ByteTag;
import com.iCo.util.nbt.CompoundTag;
import com.iCo.util.nbt.IntTag;
import com.iCo.util.nbt.ListTag;
import com.iCo.util.nbt.NBTInputStream;
import com.iCo.util.nbt.NBTOutputStream;
import com.iCo.util.nbt.ShortTag;
import com.iCo.util.nbt.StringTag;
import com.iCo.util.nbt.Tag;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Controls inventory for monetary use (InventoryDB / «физические деньги»).
 *
 * <p><b>Совместимость с HaswellCore (CraftBukkit + Forge, 1.7.10).</b>
 * Исходная реализация пересобирала {@code Inventory} из четырёх полей
 * ({@code Count/Slot/Damage/id}) и перезаписывала {@code players/*.dat}
 * напрямую. На Forge-сервере это безвозвратно удаляло NBT предметов (чары,
 * названия, лор, данные модов) и все неизвестные теги файла игрока; слоты брони
 * 100..103 вызывали {@code ArrayIndexOutOfBoundsException}, а теги
 * {@code TAG_Int_Array} вообще не читались вендорной NBT-библиотекой.</p>
 *
 * <p>Теперь офлайн-баланс меняется точечно: все сторонние теги файла и
 * CompoundTag каждого предмета сохраняются без изменений, заменяются только
 * записи валюты. Запись идёт через временный файл + backup + rename, чтобы
 * сбой/выключение сервера не оставил битый {@code .dat}.</p>
 *
 * @author SpaceManiac
 * @author Nijikokun
 * @author RasTaIARI
 */
public class InventoryDB {

    /** Слоты 0..35 — основной инвентарь; 100..103 — броня, её не трогаем. */
    private static final int MAIN_INVENTORY_SLOTS = 36;

    private final File dataDir;

    public InventoryDB() {
        // Раньше путь строился из getName() относительно CWD сервера и ломался
        // на мирах с нестандартным именем/расположением. getWorldFolder()
        // возвращает реальный каталог мира, который использует ядро.
        File world = null;
        try {
            if(iConomy.Server != null && !iConomy.Server.getWorlds().isEmpty())
                world = iConomy.Server.getWorlds().get(0).getWorldFolder();
        } catch (RuntimeException ignored) {
            // До загрузки миров хотя бы не роняем включение плагина.
        }
        dataDir = new File(world == null ? new File(".") : world, "players");
    }

    /** Имя счёта используется как имя файла — разрешаем ник и UUID. */
    private File playerFile(String name) {
        // Современные офлайн-файлы называются UUID с дефисами; старое
        // ограничение 16 символов без '-' делало такие счета невидимыми.
        if (name == null || !name.matches("[A-Za-z0-9_-]{1,36}"))
            return null;

        File byName = new File(dataDir, name + ".dat");
        if(byName.isFile())
            return byName;

        // HaswellCore может хранить players/<uuid>.dat; сопоставляем ник через
        // OfflinePlayer.getUniqueId(), не перебирая весь каталог.
        File byUuid = uuidFile(name);
        return byUuid != null ? byUuid : byName;
    }

    private File uuidFile(String name) {
        if(iConomy.Server == null)
            return null;
        try {
            Method lookup = org.bukkit.Server.class.getMethod(
                    "getOfflinePlayer", String.class);
            Object offline = lookup.invoke(iConomy.Server, name);
            if(offline == null)
                return null;
            Method uuid = org.bukkit.OfflinePlayer.class.getMethod("getUniqueId");
            Object id = uuid.invoke(offline);
            if(id == null)
                return null;
            File file = new File(dataDir, id + ".dat");
            return file.isFile() ? file : null;
        } catch (Exception ex) {
            return null;
        } catch (LinkageError ex) {
            return null;
        }
    }

    public List<String> getAllPlayers() {
        ArrayList<String> result = new ArrayList<String>();
        String[] files = dataDir.list();

        if (files == null)
            return result;

        for (String file : files)
            if (file.endsWith(".dat"))
                result.add(displayName(file.substring(0, file.length() - 4)));

        return result;
    }

    /** UUID-имя файла показываем в /money top ником, если ядро знает игрока. */
    private String displayName(String base) {
        if(iConomy.Server == null || base.indexOf('-') < 0)
            return base;
        try {
            Method lookup = org.bukkit.Server.class.getMethod(
                    "getOfflinePlayer", UUID.class);
            Object offline = lookup.invoke(iConomy.Server, UUID.fromString(base));
            if(offline == null)
                return base;
            Method name = org.bukkit.OfflinePlayer.class.getMethod("getName");
            Object found = name.invoke(offline);
            if(found != null && !String.valueOf(found).trim().isEmpty())
                return String.valueOf(found);
        } catch (Exception ex) {
            // Неизвестный UUID или старое ядро: оставляем имя файла.
        } catch (LinkageError ex) {
            // Отличающееся API не должно ломать чтение каталога.
        }
        return base;
    }

    public boolean dataExists(String name) {
        File file = playerFile(name);
        return file != null && file.isFile();
    }

    /** @return false, если баланс физически изменить не удалось. */
    public boolean setBalance(String name, double balance) {
        Player player = iConomy.Server == null ? null : iConomy.Server.getPlayer(name);

        if (player != null && player.isOnline()) {
            ItemStack[] stacks = player.getInventory().getContents().clone();

            try {
                setBalance(stacks, balance);
            } catch (RuntimeException ex) {
                Common.warn("[iCo/InvDB] не удалось разместить баланс " + balance
                        + " в инвентаре " + name + ": " + ex.getMessage());
                return false;
            }

            player.getInventory().setContents(stacks);
            player.updateInventory();
            return true;
        }

        File file = playerFile(name);
        if (file == null || !file.isFile())
            return false;

        CompoundTag root = readRoot(file, name);
        return root != null && writeBalance(file, name, root, balance);
    }

    public double getBalance(String name) {
        Player player = iConomy.Server == null ? null : iConomy.Server.getPlayer(name);

        if (player != null && player.isOnline())
            return getBalance(player.getInventory().getContents());

        File file = playerFile(name);
        if (file == null || !file.isFile())
            return Constants.Nodes.Balance.getDouble();

        CompoundTag root = readRoot(file, name);
        return root == null ? Constants.Nodes.Balance.getDouble() : nbtBalance(root);
    }

    /** Достоверный баланс для операций: null означает ошибку, не стартовый баланс. */
    public Double getBalanceChecked(String name) {
        try {
            Material major = currencyMaterial(Constants.Nodes.DatabaseMajorItem, "GOLD_INGOT");
            Material minor = currencyMaterial(Constants.Nodes.DatabaseMinorItem, "IRON_INGOT");
            if(major == null || minor == null || major == minor) {
                Common.warn("[iCo/InvDB] материалы валюты недоступны или совпадают");
                return null;
            }
            Player player = iConomy.Server == null ? null : iConomy.Server.getPlayer(name);
            if(player != null && player.isOnline()) {
                ItemStack[] contents = player.getInventory().getContents();
                if(contents == null) return null;
                return Double.valueOf(getBalance(contents));
            }
            File file = playerFile(name);
            if(file == null || !file.isFile()) return null;
            CompoundTag root = readRoot(file, name);
            if(root == null || !validInventoryContents(root.getValue().get("Inventory"), major, minor)) {
                Common.warn("[iCo/InvDB] не удалось прочитать корректный Inventory у " + name);
                return null;
            }
            return Double.valueOf(nbtBalance(root));
        } catch(RuntimeException ex) {
            Common.warn("[iCo/InvDB] не удалось прочитать баланс " + name + ": " + ex);
            return null;
        }
    }

    // ---------------------------------------------------------------------
    // Работа с NBT файла игрока
    // ---------------------------------------------------------------------

    private CompoundTag readRoot(File file, String name) {
        NBTInputStream in = null;

        try {
            in = new NBTInputStream(new FileInputStream(file));
            Tag root = in.readTag();

            if (!(root instanceof CompoundTag)) {
                Common.warn("[iCo/InvDB] " + file + ": корневой тег не TAG_Compound");
                return null;
            }

            return (CompoundTag) root;
        } catch (Exception ex) {
            // Не перезаписываем файл, который не смогли прочитать: это данные
            // Forge/модов, а не ошибка баланса.
            Common.warn("[iCo/InvDB] не удалось прочитать данные игрока " + name + ": " + ex);
            return null;
        } finally {
            if (in != null)
                try { in.close(); } catch (IOException ignored) { }
        }
    }

    /**
     * Материал валюты из Config.yml. Поддерживаются имена 1.13+
     * ({@code GOLD_INGOT}, {@code minecraft:gold_ingot}) и числовые ID старых
     * конфигов (266/265). {@code getMaterial(int)} и {@code getId()} нужны
     * только для чтения legacy-NBT 1.7.10.
     */
    private static Material currencyMaterial(Constants.Nodes node, String fallback) {
        Object value = node.getValue();
        if(value instanceof Number) {
            Material legacy = legacyMaterial(((Number) value).intValue());
            if(legacy != null)
                return legacy;
        } else {
            String name = String.valueOf(value).trim();
            if(name.toLowerCase(Locale.US).startsWith("minecraft:"))
                name = name.substring("minecraft:".length());
            try {
                Material found = Material.matchMaterial(name);
                if(found != null)
                    return found;
            } catch (Throwable ignored) { }
            try {
                Material legacy = legacyMaterial(Integer.parseInt(name));
                if(legacy != null)
                    return legacy;
            } catch (NumberFormatException ignored) { }
        }
        // Неверная настройка не должна незаметно выбирать другой предмет:
        // иначе плагин может удалить золото вместо настроенной валюты.
        if(value == null || String.valueOf(value).trim().isEmpty())
            return Material.matchMaterial(fallback);
        return null;
    }

    private static Material legacyMaterial(int id) {
        try {
            return Material.getMaterial(id);
        } catch (Throwable ex) {
            // На ядрах 1.13+ числовой API удалён; строковые имена уже
            // обработаны выше, поэтому это только фолбэк для старых файлов.
            return null;
        }
    }

    private static boolean modernItemIds() {
        try {
            return Material.matchMaterial("minecraft:gold_ingot") != null;
        } catch (Throwable ex) {
            return false;
        }
    }

    private double nbtBalance(CompoundTag root) {
        Tag inventory = root.getValue().get("Inventory");
        if (!(inventory instanceof ListTag))
            return Constants.Nodes.Balance.getDouble();

        Material major = currencyMaterial(Constants.Nodes.DatabaseMajorItem, "GOLD_INGOT");
        Material minor = currencyMaterial(Constants.Nodes.DatabaseMinorItem, "IRON_INGOT");
        // null == null: без этой проверки неизвестные ядру предметы считались
        // бы основной валютой и приписывались к балансу игрока.
        if(major == null || minor == null)
            return Constants.Nodes.Balance.getDouble();

        double balance = 0.0;

        for (Object entry : ((ListTag) inventory).getValue()) {
            if (!(entry instanceof CompoundTag))
                continue;

            CompoundTag item = (CompoundTag) entry;
            // Онлайн-баланс считается только по слотам 0..35; валюта в броне
            // не должна приписываться к балансу офлайн-игрока.
            int slot = itemSlot(item);
            if(slot < 0 || slot >= MAIN_INVENTORY_SLOTS)
                continue;

            Material id = itemMaterial(item);
            int count = itemCount(item);

            if (id == major)
                balance += count;
            else if (id == minor)
                balance += count * 0.01;
        }

        return balance;
    }

    /** Не переписываем неизвестный или повреждённый список предметов. */
    private static boolean validInventoryTag(Tag tag) {
        if(!(tag instanceof ListTag)) return false;
        ListTag<?> list = (ListTag<?>) tag;
        if(list.getType() != CompoundTag.class
                && !(list.getValue().isEmpty() && list.getType() == com.iCo.util.nbt.EndTag.class))
            return false;
        for(Object item : list.getValue())
            if(!(item instanceof CompoundTag)) return false;
        return true;
    }

    /** Проверяем слоты и валютные стаки до чтения или замены предметов. */
    private boolean validInventoryContents(Tag tag, Material major, Material minor) {
        if(!validInventoryTag(tag) || major == null || minor == null || major == minor)
            return false;
        boolean[] occupied = new boolean[MAIN_INVENTORY_SLOTS];
        for(Object entry : ((ListTag<?>) tag).getValue()) {
            CompoundTag item = (CompoundTag) entry;
            Tag slotTag = item.getValue().get("Slot");
            if(!(slotTag instanceof ByteTag) && !(slotTag instanceof IntTag)) return false;
            int slot = itemSlot(item);
            if(slot < 0 || slot > 255) return false;
            if(slot >= MAIN_INVENTORY_SLOTS) continue; // броня и модовые слоты не меняются
            if(occupied[slot]) return false;
            occupied[slot] = true;
            Material material = itemMaterial(item);
            if(material == major || material == minor) {
                Tag count = item.getValue().get("Count");
                if(!(count instanceof ByteTag) && !(count instanceof IntTag)) return false;
                int size = itemCount(item);
                if(size <= 0 || size > maxStack(material)) return false;
            }
        }
        return true;
    }

    /** InventoryDB хранит только целые сотые; дробные остатки не теряем. */
    private static long currencyUnits(double balance) {
        if(!Common.isFinite(balance) || balance < 0.0 || balance > 1000000000.0)
            return -1L;
        double units = balance * 100.0;
        double rounded = Math.rint(units);
        return Math.abs(units - rounded) <= 0.0000001 ? (long) rounded : -1L;
    }

    private boolean writeBalance(File file, String name, CompoundTag root, double balance) {
        long remaining = currencyUnits(balance);
        if(remaining < 0) {
            Common.warn("[iCo/InvDB] некорректный или непредставимый баланс " + balance
                    + " для " + name + "; файл не изменён");
            return false;
        }

        Material major = currencyMaterial(Constants.Nodes.DatabaseMajorItem, "GOLD_INGOT");
        Material minor = currencyMaterial(Constants.Nodes.DatabaseMinorItem, "IRON_INGOT");
        if(major == null || minor == null || major == minor) {
            Common.warn("[iCo/InvDB] материалы валюты недоступны или совпадают; файл не изменён");
            return false;
        }

        Tag inventoryTag = root.getValue().get("Inventory");
        if(!validInventoryContents(inventoryTag, major, minor)) {
            Common.warn("[iCo/InvDB] некорректный Inventory у " + name + "; файл не изменён");
            return false;
        }
        ListTag inventory = (ListTag) inventoryTag;

        List<CompoundTag> items = new ArrayList<CompoundTag>();
        boolean[] occupied = new boolean[MAIN_INVENTORY_SLOTS];

        if (inventory != null) {
            for (Object entry : inventory.getValue()) {
                if (!(entry instanceof CompoundTag))
                    continue;

                CompoundTag item = (CompoundTag) entry;
                int slot = itemSlot(item);
                Material id = itemMaterial(item);

                // Старую валюту убираем только из основного инвентаря: предметы
                // в слотах брони/offhand/модов не считаются деньгами и должны
                // остаться в players/*.dat без изменений.
                if ((id == major || id == minor)
                        && slot >= 0 && slot < MAIN_INVENTORY_SLOTS)
                    continue;

                items.add(item);

                if (slot >= 0 && slot < occupied.length)
                    occupied[slot] = true;
            }
        }

        for (int slot = 0; slot < occupied.length && remaining > 0; slot++) {
            if (occupied[slot])
                continue;

            Material id;
            int count;
            if (remaining >= 100) {
                id = major;
                count = (int) Math.min(remaining / 100, maxStack(major));
            } else {
                id = minor;
                count = (int) Math.min(remaining, maxStack(minor));
            }

            if (count <= 0 || id == null)
                break;

            items.add(currencyItem(slot, id, count));
            remaining -= (id == major) ? count * 100L : count;
        }

        if (remaining > 0) {
            Common.warn("[iCo/InvDB] в инвентаре " + name + " нет места для баланса "
                    + balance + "; файл не изменён");
            return false;
        }

        // Сохраняем имя корневого тега и все остальные корневые теги
        // (ForgeData, модовые данные, EnderItems, Attributes и т.д.).
        // Порядок корневых тегов Forge сохраняется, как и в CompoundTag.
        Map<String, Tag> values = new LinkedHashMap<String, Tag>(root.getValue());
        values.put("Inventory", new ListTag("Inventory", CompoundTag.class, items));
        return writeRootAtomically(file, name, new CompoundTag(root.getName(), values));
    }

    private boolean writeRootAtomically(File file, String name, CompoundTag root) {
        File tmp = null;
        File backup = new File(file.getParentFile(), file.getName() + ".bak");
        NBTOutputStream out = null;

        try {
            // Фиксированное имя .tmp мешало при параллельной записи двух
            // файлов игрока; createTempFile даёт уникальный временный файл.
            tmp = File.createTempFile("." + file.getName() + "-", ".tmp",
                    file.getParentFile());
            out = new NBTOutputStream(new FileOutputStream(tmp));
            out.writeTag(root);
            out.close(); // закрываем GZIP до rename, иначе файл недофинализирован
            out = null;

            if (backup.exists() && !backup.delete())
                Common.warn("[iCo/InvDB] не удалось удалить старый backup: " + backup);

            // File.renameTo() не гарантирует замену на всех ФС и просто
            // возвращает false; Files.move с REPLACE_EXISTING ведёт себя так же,
            // как Manager.atomicWrite() для accounts.mini.
            if (file.exists())
                move(file.toPath(), backup.toPath());

            try {
                move(tmp.toPath(), file.toPath());
            } catch (IOException ex) {
                boolean restored = false;
                if (backup.exists()) {
                    try {
                        move(backup.toPath(), file.toPath());
                        restored = true;
                    } catch (IOException restore) {
                        Common.warn("[iCo/InvDB] не удалось восстановить " + file
                                + " из backup: " + restore);
                    }
                }
                Common.warn("[iCo/InvDB] не удалось записать " + file
                        + (restored ? "; исходный файл восстановлен из backup"
                                    : "; исходный файл остался в " + backup));
                return false;
            }

            backup.delete();
            return true;
        } catch (Exception ex) {
            Common.warn("[iCo/InvDB] ошибка записи данных игрока " + name + ": " + ex);
            return false;
        } finally {
            if (out != null)
                try { out.close(); } catch (IOException ignored) { }
            if (tmp != null && tmp.exists())
                tmp.delete();
        }
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException | UnsupportedOperationException ex) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private CompoundTag currencyItem(int slot, Material material, int count) {
        Map<String, Tag> values = new LinkedHashMap<String, Tag>();
        values.put("Count", new ByteTag("Count", (byte) count));
        values.put("Slot", new ByteTag("Slot", (byte) slot));
        values.put("Damage", new ShortTag("Damage", (short) 0));
        values.put("id", itemIdTag(material));
        return new CompoundTag("", values);
    }

    /** 1.7.10 хранит числовой id, 1.13+ — строковый namespaced id. */
    private Tag itemIdTag(Material material) {
        if(modernItemIds())
            return new StringTag("id",
                    "minecraft:" + material.name().toLowerCase(Locale.US));
        return new ShortTag("id", (short) legacyId(material));
    }

    private static int legacyId(Material material) {
        try {
            return material.getId();
        } catch (Throwable ex) {
            return 0;
        }
    }

    private Material itemMaterial(CompoundTag item) {
        Tag id = item.getValue().get("id");
        if (id instanceof ShortTag)
            return legacyMaterial(((ShortTag) id).getValue() & 0xFFFF);
        if (id instanceof IntTag)
            return legacyMaterial(((IntTag) id).getValue());
        if (id instanceof StringTag) {
            String name = ((StringTag) id).getValue();
            if(name.toLowerCase(Locale.US).startsWith("minecraft:"))
                name = name.substring("minecraft:".length());
            try {
                return Material.matchMaterial(name);
            } catch (Throwable ex) {
                return null;
            }
        }
        return null;
    }

    private int itemCount(CompoundTag item) {
        Tag count = item.getValue().get("Count");
        if (count instanceof ByteTag)
            return ((ByteTag) count).getValue() & 0xFF;
        if (count instanceof IntTag)
            return ((IntTag) count).getValue();
        return 0;
    }

    private int itemSlot(CompoundTag item) {
        Tag slot = item.getValue().get("Slot");
        if (slot instanceof ByteTag)
            return ((ByteTag) slot).getValue() & 0xFF;
        if (slot instanceof IntTag)
            return ((IntTag) slot).getValue();
        return -1;
    }

    private int maxStack(Material material) {
        return material == null ? 64 : material.getMaxStackSize();
    }

    // ---------------------------------------------------------------------
    // Онлайн-инвентарь (стандартный Bukkit API)
    // ---------------------------------------------------------------------

    private void setBalance(ItemStack[] contents, double balance) {
        Material major = currencyMaterial(Constants.Nodes.DatabaseMajorItem, "GOLD_INGOT");
        Material minor = currencyMaterial(Constants.Nodes.DatabaseMinorItem, "IRON_INGOT");
        if(major == null || minor == null || major == minor)
            throw new RuntimeException("материалы валюты недоступны или совпадают");
        long remaining = currencyUnits(balance);
        if(remaining < 0)
            throw new RuntimeException("некорректный или непредставимый баланс " + balance);

        int limit = Math.min(contents.length, MAIN_INVENTORY_SLOTS);
        for(int i = 0; i < limit; ++i) {
            ItemStack item = contents[i];
            if(item != null && (item.getType() == major || item.getType() == minor))
                contents[i] = null;
        }
        for(int i = 0; i < limit && remaining > 0; ++i) {
            if(contents[i] != null) continue;
            boolean whole = remaining >= 100;
            Material material = whole ? major : minor;
            int count = (int) Math.min(whole ? remaining / 100 : remaining, maxStack(material));
            if(count <= 0) break;
            contents[i] = new ItemStack(material, count);
            remaining -= whole ? count * 100L : count;
        }
        if(remaining > 0)
            throw new RuntimeException("Unable to set balance, inventory is overfull");
    }

    private double getBalance(ItemStack[] contents) {
        double balance = 0;
        Material major = currencyMaterial(Constants.Nodes.DatabaseMajorItem, "GOLD_INGOT");
        Material minor = currencyMaterial(Constants.Nodes.DatabaseMinorItem, "IRON_INGOT");
        if(major == null || minor == null)
            return balance;

        int limit = Math.min(contents.length, MAIN_INVENTORY_SLOTS);
        for (int i = 0; i < limit; ++i) {
            ItemStack item = contents[i];
            if (item != null)
                if (item.getType() == major)
                    balance += item.getAmount();
                else if (item.getType() == minor)
                    balance += 0.01 * item.getAmount();
        }

        return balance;
    }
}
