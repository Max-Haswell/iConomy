package com.iCo;

import com.iCo.IO.Database;
import com.iCo.IO.mini.Arguments;
import com.iCo.IO.mini.Mini;
import com.iCo.IO.mini.file.Manager;
import com.iCo.command.Parser;
import com.iCo.system.Transactions;
import com.iCo.system.events.HoldingsUpdate;
import com.iCo.util.Common;
import com.iCo.util.Messaging;
import com.iCo.util.nbt.ByteArrayTag;
import com.iCo.util.nbt.CompoundTag;
import com.iCo.util.nbt.NBTConstants;
import com.iCo.util.nbt.NBTInputStream;
import com.iCo.util.nbt.NBTOutputStream;
import com.iCo.util.nbt.StringTag;
import com.iCo.util.nbt.Tag;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * JUnit-проверки портирования, третьего (v7.16) и четвёртого (v7.17)
 * аудитов. Не требуют
 * Bukkit-сервера: тестируются только чистые Java-компоненты (MiNiDB, NBT,
 * форматирование, конфигурация, слой совместимости LWC).
 */
public class PortingSelfTest {

    @Test
    public void lwcWrapperDelegatesCurrencyNames() {
        Constants.Nodes.Major.setValue(Arrays.asList("Dollar", "Dollars"));
        List<String> names = com.iCo6.Constants.Nodes.Major.getStringList();

        assertEquals(Arrays.asList("Dollar", "Dollars"), names);
        names.clear();
        assertEquals("Dollar", com.iCo6.Constants.Nodes.Major.getStringList().get(0));
    }

    @Test
    public void miniArgumentsKeepSpaces() {
        Arguments row = new Arguments("Best Player");
        row.setValue("balance", 30.0);
        assertEquals("30.0", row.getValue("balance"));
        assertEquals("best player", row.getKey());
        assertTrue(row.toString().contains("balance:30.0"));
    }

    @Test
    public void argumentsMissingKeyIsSafe() {
        Arguments row = new Arguments("Bob");
        assertNull(row.getValue("missing"));
        assertNull(row.getArray("missing"));
        assertFalse(row.getBoolean("missing"));
        try {
            row.getDouble("missing");
            fail("Отсутствующий ключ должен давать NumberFormatException");
        } catch (NumberFormatException expected) {
            // Корректное поведение: вызывающий может подставить значение по умолчанию.
        }
    }

    @Test
    public void miniWriteIsAtomicAndComplete() throws Exception {
        File directory = Files.createTempDirectory("iconomy-mini-test").toFile();
        try {
            Manager manager = new Manager(directory.getPath(), "accounts.mini", true);
            assertTrue(manager.atomicWrite(Arrays.asList(
                    "Bob balance:30.0 status:0", "Ann balance:12.5 status:0")));

            File file = new File(directory, "accounts.mini");
            List<String> lines = Files.readAllLines(file.toPath(), Charset.forName("UTF-8"));
            assertEquals(2, lines.size());
            assertEquals("Bob balance:30.0 status:0", lines.get(0));

            // Повторная запись заменяет файл целиком и не оставляет .tmp.
            assertTrue(manager.atomicWrite(Arrays.asList("Solo balance:1.0 status:0")));
            lines = Files.readAllLines(file.toPath(), Charset.forName("UTF-8"));
            assertEquals(1, lines.size());
            assertEquals(0, directory.listFiles(new java.io.FilenameFilter() {
                public boolean accept(File dir, String name) {
                    return name.endsWith(".tmp");
                }
            }).length);
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void miniRemovalIsPersistedAndDoesNotResurrect() throws Exception {
        File directory = Files.createTempDirectory("iconomy-mini-remove").toFile();
        try {
            Mini mini = new Mini(directory.getPath(), "accounts.mini");
            Arguments bob = new Arguments("Bob");
            bob.setValue("balance", 30.0);
            Arguments ann = new Arguments("Ann");
            ann.setValue("balance", 12.5);
            mini.addIndex(bob);
            mini.addIndex(ann);
            mini.update();

            mini.removeIndex("Bob");
            mini.update();

            Mini reloaded = new Mini(directory.getPath(), "accounts.mini");
            assertFalse("Удалённый счёт вернулся из pushedIndexes", reloaded.hasIndex("bob"));
            assertTrue(reloaded.hasIndex("ann"));
            assertEquals(1, reloaded.getIndices().size());
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void managerReadAndDeduplicateUseUtf8() throws Exception {
        File directory = Files.createTempDirectory("iconomy-utf8-test").toFile();
        try {
            Manager manager = new Manager(directory.getPath(), "accounts.mini", true);
            String cyrillic = "Игрок balance:30.0 status:0";
            assertTrue(manager.atomicWrite(Arrays.asList(cyrillic, cyrillic)));
            assertTrue(manager.read());
            assertEquals(cyrillic, manager.getLines().get(0));

            manager.removeDuplicates();
            List<String> lines = Files.readAllLines(
                    new File(directory, "accounts.mini").toPath(), Charset.forName("UTF-8"));
            assertEquals(1, lines.size());
            assertEquals(cyrillic, lines.get(0));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void nbtAcceptsStringItemIdsForModernMinecraft() throws Exception {
        Map<String, Tag> item = new HashMap<String, Tag>();
        item.put("id", new StringTag("id", "minecraft:gold_ingot"));
        CompoundTag root = new CompoundTag("", item);

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        NBTOutputStream out = new NBTOutputStream(buffer, false);
        out.writeTag(root);
        out.close();

        NBTInputStream in = new NBTInputStream(
                new ByteArrayInputStream(buffer.toByteArray()), false);
        CompoundTag restored = (CompoundTag) in.readTag();
        in.close();

        assertEquals("minecraft:gold_ingot",
                ((StringTag) restored.getValue().get("id")).getValue());
    }

    @Test
    public void nbtRejectsDeeplyNestedLists() throws Exception {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(NBTConstants.TYPE_LIST);
        payload.write(0);
        payload.write(0); // длина имени корневого тега
        for (int i = 0; i < 2000; i++) {
            payload.write(NBTConstants.TYPE_LIST);
            payload.write(0);
            payload.write(0);
            payload.write(0);
            payload.write(1); // length = 1
        }
        payload.write(NBTConstants.TYPE_END);
        payload.write(0);
        payload.write(0);
        payload.write(0);
        payload.write(0); // length = 0

        NBTInputStream in = new NBTInputStream(
                new ByteArrayInputStream(payload.toByteArray()), false);
        try {
            in.readTag();
            fail("Вложенные TAG_List приняты без ограничения глубины");
        } catch (IOException expected) {
            // Битый .dat отклонён до переполнения стека главного потока ядра.
        } finally {
            in.close();
        }
    }

    @Test
    public void uuidMigrationScriptIsSafe() throws Exception {
        String sql = new String(Files.readAllBytes(
                new File("src/resources/SQL/Core/Migrate-Add-UUID.sql").toPath()),
                Charset.forName("UTF-8"));
        assertTrue(sql.contains("ADD COLUMN uuid"));
        assertFalse(sql.contains("DROP TABLE"));
    }

    @Test
    public void postgreTableIsNotQuoted() throws Exception {
        String sql = new String(Files.readAllBytes(
                new File("src/resources/SQL/Core/Create-Table-postgre.sql").toPath()),
                Charset.forName("UTF-8"));
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS %1s"));
        assertFalse("Цитата в имени таблицы ломает все запросы Queried",
                sql.contains("\"%1s\""));
    }

    @Test
    public void accountStorageContractExists() {
        assertTrue(new com.iCo.system.QueriedStorage()
                instanceof com.iCo.system.AccountStorage);
    }

    @Test
    public void transactionTableNameIsSanitized() {
        Constants.reset();
        Constants.Nodes.DatabaseTable.setValue("iCo; DROP TABLE x");
        assertEquals("iConomy_transactions", Transactions.transactionTable());
        Constants.Nodes.DatabaseTable.setValue("iConomy");
        assertEquals("iConomy_transactions", Transactions.transactionTable());
        Constants.reset();
    }

    @Test
    public void constantsResetRestoresDefaults() {
        Constants.Nodes.Logging.setValue(Boolean.TRUE);
        assertTrue(Constants.Nodes.Logging.getBoolean());
        Constants.reset();
        assertFalse(Constants.Nodes.Logging.getBoolean());
    }

    @Test
    public void commonGuardsAmounts() {
        assertTrue(Common.isFinite(1.5));
        assertFalse(Common.isFinite(Double.NaN));
        assertFalse(Common.isFinite(Double.POSITIVE_INFINITY));
        assertEquals(0, Common.boundedTop(-5));
        assertEquals(5, Common.boundedTop(5));
        assertEquals(1000, Common.boundedTop(99999));
    }

    @Test
    public void formattedHandlesTrailingDotAndNegativeMinor() {
        Constants.reset();
        List<String> major = Arrays.asList("Dollar", "Dollars");
        List<String> minor = Arrays.asList("Coin", "Coins");
        Constants.Nodes.AllowMinor.setValue(Boolean.TRUE);
        Constants.Nodes.isSplit.setValue(Boolean.TRUE);
        assertTrue(Common.formatted("1.", major, minor).contains("Dollar"));
        assertEquals("-50 Coins", Common.formatted("-0.50", major, minor));
        Constants.reset();
    }

    @Test
    public void parserHandlerIsNullSafe() {
        assertEquals(null, new Parser().getHandler());
    }

    @Test
    public void messagingColorCodesAndEscaping() {
        assertEquals("\u00A72", Messaging.parse("<green>"));
        assertEquals("&a \u00A7a \u00A7r \u00A7k",
                Messaging.parse("&&a &A &r &k"));
        assertTrue(Messaging.parse("&a", true).contains("\033["));
        assertFalse("ANSI должен добавлять send(), а не colorize()",
                Messaging.colorize("<green>").contains("\033"));
    }

    @Test
    public void messagingArgumentIsSinglePass() {
        LinkedHashMap<String, Object> args = new LinkedHashMap<String, Object>();
        args.put("name", "+amount");
        args.put("amount", Integer.valueOf(5));
        assertEquals("+amount", Messaging.argument("+name", args));

        args.clear();
        args.put("a,b", "X");
        assertEquals("X X", Messaging.argument("+a +b", args));
    }

    @Test
    public void argumentsWithKeyPreservesValues() {
        Arguments row = new Arguments("Bob");
        row.setValue("balance", 30.0);
        Arguments renamed = row.withKey("Ann");
        assertEquals("ann", renamed.getKey());
        assertEquals("30.0", renamed.getValue("balance"));
        assertEquals("bob", row.getKey());
    }

    @Test
    public void miniAlterIndexRenamesTheRowItself() throws Exception {
        File directory = Files.createTempDirectory("iconomy-alter-test").toFile();
        try {
            Mini mini = new Mini(directory.getPath(), "accounts.mini");
            Arguments bob = new Arguments("Bob");
            bob.setValue("balance", 30.0);
            mini.addIndex(bob);
            mini.update();

            assertTrue(mini.alterIndex("bob", "Ann", false));
            mini.update();

            List<String> lines = Files.readAllLines(
                    new File(directory, "accounts.mini").toPath(), Charset.forName("UTF-8"));
            assertEquals(1, lines.size());
            assertTrue("В файле остался старый ключ: " + lines.get(0),
                    lines.get(0).startsWith("ann "));
            Mini reloaded = new Mini(directory.getPath(), "accounts.mini");
            assertTrue(reloaded.hasIndex("ann"));
            assertFalse(reloaded.hasIndex("bob"));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void miniPrimitiveArraysAreNotWrittenAsObjectIds() throws Exception {
        File directory = Files.createTempDirectory("iconomy-array-test").toFile();
        try {
            Mini mini = new Mini(directory.getPath(), "arrays.mini");
            mini.addIndex(new Arguments("Bob"));
            assertTrue("addIndex должен быть виден до update()", mini.hasIndex("bob"));
            mini.setArgument("bob", "values", new double[] { 1.5, 2.5 }, false);
            mini.update();

            Mini reloaded = new Mini(directory.getPath(), "arrays.mini");
            assertEquals("1.5,2.5", reloaded.getArguments("bob").getValue("values"));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void parserCommandListHasNoDuplicates() {
        Parser parser = new Parser();
        parser.add("/money +name", null);
        parser.add("/money -p|pay +name +amount:empty", null);
        parser.add("/money -t|top", null);
        assertEquals(1, parser.getCommands().length);
        assertEquals("money", parser.getCommands()[0]);
    }

    @Test
    public void byteArrayTagPrintsUnsignedHex() {
        String text = new ByteArrayTag("B", new byte[] { (byte) -1, 0x0F }).toString();
        assertTrue(text.contains("FF 0F"));
        assertFalse(text.contains("FFFFFFFF"));
    }

    @Test
    public void nbtAcceptsNullTagName() throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        NBTOutputStream out = new NBTOutputStream(buffer, false);
        out.writeTag(new StringTag(null, "x"));
        out.close();

        NBTInputStream in = new NBTInputStream(
                new ByteArrayInputStream(buffer.toByteArray()), false);
        Tag parsed = in.readTag();
        in.close();
        assertEquals("", parsed.getName());
        assertEquals("x", ((StringTag) parsed).getValue());
    }

    @Test
    public void jdbcUrlDoesNotDoublePrefix() {
        assertEquals("jdbc:h2:mem:test", Database.jdbcUrl("h2:mem:test"));
        assertEquals("jdbc:mysql://host/db", Database.jdbcUrl("jdbc:mysql://host/db"));
        assertEquals("jdbc:", Database.jdbcUrl(null));
    }

    @Test
    public void holdingsUpdateKeepsDebitDirection() {
        HoldingsUpdate debit = new HoldingsUpdate("Bob", 100.0, 90.0, 10.0);
        debit.setAmount(20.0);
        assertEquals(80.0, debit.getBalance(), 0.0);

        HoldingsUpdate credit = new HoldingsUpdate("Bob", 100.0, 110.0, 10.0);
        credit.setAmount(20.0);
        assertEquals(120.0, credit.getBalance(), 0.0);

        HoldingsUpdate invalid = new HoldingsUpdate("Bob", 100.0, 90.0, 10.0);
        invalid.setAmount(-5.0);
        assertEquals(100.0, invalid.getBalance(), 0.0);
    }

    private static void cleanup(File directory) {
        File[] files = directory.listFiles();
        if (files != null)
            for (File file : files)
                file.delete();
        directory.delete();
    }
}
