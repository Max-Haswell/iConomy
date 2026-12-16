package com.iCo;

import com.iCo.IO.Database;
import com.iCo.command.Handler;
import com.iCo.command.exceptions.InvalidUsage;
import com.iCo.IO.mini.Arguments;
import com.iCo.IO.mini.Mini;
import com.iCo.IO.mini.file.Manager;
import com.iCo.command.Parser;
import com.iCo.system.Account;
import com.iCo.system.Interest;
import com.iCo.system.Queried;
import com.iCo.system.Transaction;
import com.iCo.system.Transactions;
import com.iCo.system.events.HoldingsUpdate;
import com.iCo.util.Common;
import com.iCo.util.Messaging;
import com.iCo.util.VaultBridge;
import com.iCo.util.nbt.ByteArrayTag;
import com.iCo.util.nbt.ByteTag;
import com.iCo.util.nbt.CompoundTag;
import com.iCo.util.nbt.IntArrayTag;
import com.iCo.util.nbt.ListTag;
import com.iCo.util.nbt.LongArrayTag;
import com.iCo.util.nbt.NBTConstants;
import com.iCo.util.nbt.NBTInputStream;
import com.iCo.util.nbt.NBTOutputStream;
import com.iCo.util.nbt.StringTag;
import com.iCo.util.nbt.Tag;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * JUnit-проверки портирования, третьего (v7.16), четвёртого (v7.17),
 * пятого (v7.18), шестого (v7.19), седьмого (v7.20) аудитов и
 * локализации конфигов (v7.21). Не требуют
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
        assertEquals("", Database.jdbcUrl(null));
        assertEquals("", Database.jdbcUrl("   "));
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


    // -----------------------------------------------------------------
    // Пятый полный аудит (v7.18)
    // -----------------------------------------------------------------

    @Test
    public void messagingArrayArgumentIsSinglePassAndLongestFirst() {
        assertEquals("b 1", Messaging.argument("a 1",
                new Object[] { "a", "b" }, new Object[] { "b", "c" }));
        assertEquals("X", Messaging.argument("ab",
                new Object[] { "a", "ab" }, new Object[] { "Y", "X" }));
        assertEquals("Y Y", Messaging.argument("a ab",
                new Object[] { "a,ab" }, new Object[] { "Y" }));
        assertEquals("", Messaging.argument(null,
                new Object[] { "a" }, new Object[] { "b" }));
    }

    @Test
    public void messagingHexColorAndResetCodes() {
        String hex = "&x&f&f&0&0&0&0";
        assertEquals("\u00A7x\u00A7f\u00A7f\u00A70\u00A70\u00A70\u00A70",
                Messaging.parse(hex));
        assertFalse(Messaging.parse(hex, true).contains("\u00A7"));
        assertEquals("\u00A7r", Messaging.colorize("<r>"));
        assertEquals("\u00A7r", Messaging.colorize("`e"));
    }

    @Test
    public void formattedRejectsNonFiniteAndPluralAcceptsNull() {
        Constants.reset();
        Constants.Nodes.Major.setValue(Arrays.asList("Dollar", "Dollars"));
        assertEquals("0 Dollar", Common.formatted("NaN",
                Constants.Nodes.Major.getStringList(),
                Constants.Nodes.Minor.getStringList()));
        assertEquals("0 Dollar", Common.formatted("Infinity",
                Constants.Nodes.Major.getStringList(),
                Constants.Nodes.Minor.getStringList()));
        assertEquals("0 B", Common.readableSize(-1L));
        assertEquals("0 ms", Common.readableProfile(-1L));
        assertEquals(0, Common.plural((Double) null));
        assertEquals(0, Common.plural((Integer) null));
        assertEquals(0, Common.plural((Long) null));
        Constants.reset();
    }

    @Test
    public void constantsDatabaseUrlDefaultIsRealJdbcUrl() {
        Constants.reset();
        String url = Constants.Nodes.DatabaseUrl.toString();
        assertTrue(url.startsWith("mysql://"));
        assertFalse(url.contains("\\"));
        assertTrue(Constants.Nodes.ConvertURL.toString().startsWith("mysql://"));
        Constants.reset();
    }

    @Test
    public void safeTableNameRejectsNull() {
        assertEquals("iConomy", Queried.safeTableName(null));
        assertEquals("iConomy", Queried.safeTableName(null, false));
    }

    @Test
    public void argumentsEncodeKeysAndKeepTrailingArrayItem() {
        Arguments row = new Arguments("Bob");
        row.setValue("Best Player", "x");
        assertEquals("x", row.getValue("Best Player"));
        assertTrue(row.hasKey("Best Player"));
        row.setValue("list", "a,b,");
        assertTrue(Arrays.equals(new String[] { "a", "b", "" }, row.getArray("list")));
    }

    @Test
    public void miniFileConstructorUsesParentDirectory() throws Exception {
        File directory = Files.createTempDirectory("iconomy-file-ctor").toFile();
        try {
            Manager manager = new Manager(directory.getPath(), "accounts.mini", true);
            assertTrue(manager.atomicWrite(Arrays.asList("Bob balance:30.0 status:0")));

            Mini mini = new Mini(new File(directory, "accounts.mini"));
            assertTrue(mini.hasIndex("bob"));
            assertEquals("30.0", mini.getArguments("bob").getValue("balance"));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void miniAddIndexCopiesMutableArguments() throws Exception {
        File directory = Files.createTempDirectory("iconomy-copy-test").toFile();
        try {
            Mini mini = new Mini(directory.getPath(), "accounts.mini");
            Arguments row = new Arguments("Bob");
            row.setValue("balance", 30.0);
            mini.addIndex(row);
            row.setValue("balance", 999.0);
            assertEquals("30.0", mini.getArguments("bob").getValue("balance"));
            mini.addIndex((Arguments) null);
            assertEquals(1, mini.getIndices().size());
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void miniThreeArgumentSetterFormatsArrays() throws Exception {
        File directory = Files.createTempDirectory("iconomy-array3-test").toFile();
        try {
            Mini mini = new Mini(directory.getPath(), "arrays.mini");
            mini.addIndex(new Arguments("Bob"));
            mini.setArgument("bob", "values", new double[] { 1.5, 2.5 });
            mini.update();
            assertEquals("1.5,2.5", mini.getArguments("bob").getValue("values"));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void nbtCompoundKeepsOrderAndCopiesCollections() throws Exception {
        Map<String, Tag> source = new LinkedHashMap<String, Tag>();
        source.put("z", new ByteTag("z", (byte) 1));
        source.put("a", new ByteTag("a", (byte) 2));
        source.put("m", new ByteTag("m", (byte) 3));
        CompoundTag tag = new CompoundTag("", source);
        source.put("late", new ByteTag("late", (byte) 4));
        assertFalse(tag.getValue().containsKey("late"));

        List<Tag> items = new ArrayList<Tag>();
        items.add(new ByteTag("", (byte) 1));
        ListTag<Tag> list = new ListTag<Tag>("L", Tag.class, items);
        items.add(new ByteTag("", (byte) 2));
        assertEquals(1, list.getValue().size());

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        NBTOutputStream out = new NBTOutputStream(buffer, false);
        out.writeTag(tag);
        out.close();
        NBTInputStream in = new NBTInputStream(
                new ByteArrayInputStream(buffer.toByteArray()), false);
        CompoundTag restored = (CompoundTag) in.readTag();
        in.close();
        assertEquals(Arrays.asList("z", "a", "m"),
                new ArrayList<String>(restored.getValue().keySet()));
    }

    @Test
    public void holdingsUpdateRejectsNonFiniteAmount() {
        HoldingsUpdate debit = new HoldingsUpdate("Bob", 100.0, 90.0, 10.0);
        debit.setAmount(Double.NaN);
        assertEquals(100.0, debit.getBalance(), 0.0);
        debit.setAmount(Double.POSITIVE_INFINITY);
        assertEquals(100.0, debit.getBalance(), 0.0);
    }

    @Test
    public void parserDoesNotLeakArgumentsFromOtherCommands() {
        Parser parser = new Parser();
        parser.add("/money +name", null);
        parser.add("/money -t|top", null);
        parser.save("/money -t");
        parser.parse();
        assertNull(parser.getValue("name"));

        parser.save("/money Bob");
        parser.parse();
        assertEquals("Bob", parser.getString("name"));
    }

    @Test
    public void positiveAmountRejectsMissingArgument() {
        try {
            TestHandler.amount(null);
            fail("Отсутствующий аргумент суммы должен давать InvalidUsage");
        } catch (InvalidUsage expected) {
            // Корректное поведение: команда не падает с NullPointerException.
        }
    }

    // -----------------------------------------------------------------
    // Шестой полный аудит (v7.19)
    // -----------------------------------------------------------------

    @Test
    public void readableSizeUsesBinaryThresholdAndFraction() {
        assertEquals("1 KB", Common.readableSize(1024L));
        assertEquals("2 KB", Common.readableSize(1536L));
        assertEquals("1 MB", Common.readableSize(1024L * 1024L));
    }

    @Test
    public void readableProfileUsesExactMetricThreshold() {
        assertEquals("1 s", Common.readableProfile(TimeUnit.SECONDS.toNanos(1L)));
        assertEquals("1 m", Common.readableProfile(TimeUnit.MINUTES.toNanos(1L)));
    }

    @Test
    public void constantsRejectNonFiniteAndNullCurrencyNames() {
        Constants.reset();
        Constants.Nodes.Balance.setValue("NaN");
        assertEquals(0.0, Constants.Nodes.Balance.getDouble(), 0.0);
        Constants.Nodes.Major.setValue(Arrays.asList("Dollar", null, "Dollars"));
        assertEquals(Arrays.asList("Dollar", "Dollars"),
                Constants.Nodes.Major.getStringList());
        Constants.reset();
    }

    @Test
    public void messagingIgnoresNullAliases() {
        LinkedHashMap<String, Object> args = new LinkedHashMap<String, Object>();
        args.put(null, "X");
        args.put("", "Y");
        args.put(" , ", "Z");
        assertEquals("+name", Messaging.argument("+name", args));
        assertEquals("a", Messaging.argument("a",
                new Object[] { null }, new Object[] { "X" }));
        assertEquals("a", Messaging.argument("a",
                new Object[] { "a" }, new Object[] { null }));
    }

    @Test
    public void parserNormalizesWhitespaceAndRejectsExtraTokens() {
        Parser parser = new Parser();
        parser.add("/money +name", null);
        parser.add("/money -t|top", null);

        parser.save("  /money   Bob  ");
        parser.parse();
        assertEquals("Bob", parser.getString("name"));

        parser.save("/money -t extra");
        parser.parse();
        assertNull(parser.getHandler());

        parser.save("/money -t");
        parser.parse();
        assertEquals("/money -t|top", parser.found);
    }

    @Test
    public void parserHandlerLookupIsLocaleIndependentAndNullSafe() {
        Parser parser = new Parser();
        Handler handler = new TestHandler();
        parser.add("/Money +name", handler);
        assertEquals(handler, parser.getHandler("money"));
        assertNull(parser.getHandler(null));
        assertEquals("", parser.new Argument("x", null).getStringValue());
    }

    @Test
    public void accountWithUuidNameKeepsItsUuid() {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000001");
        assertEquals(id, new Account(id.toString()).getUniqueId());
    }

    @Test
    public void miniKeysWithSpacesRoundTrip() throws Exception {
        File directory = Files.createTempDirectory("iconomy-space-key").toFile();
        try {
            Mini mini = new Mini(directory.getPath(), "accounts.mini");
            Arguments row = new Arguments("Best Player");
            row.setValue("balance", 30.0);
            mini.addIndex(row);
            mini.update();

            List<String> lines = Files.readAllLines(
                    new File(directory, "accounts.mini").toPath(), Charset.forName("UTF-8"));
            assertTrue(lines.get(0).startsWith("best}+{player "));

            Mini reopened = new Mini(directory.getPath(), "accounts.mini");
            assertTrue(reopened.hasIndex("Best Player"));
            assertEquals("30.0", reopened.getArguments("Best Player").getValue("balance"));
            assertTrue(reopened.getIndices().containsKey("best player"));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void miniIndicesAreDecodedDeepCopies() throws Exception {
        File directory = Files.createTempDirectory("iconomy-deep-copy").toFile();
        try {
            Mini mini = new Mini(directory.getPath(), "accounts.mini");
            Arguments row = new Arguments("Bob");
            row.setValue("balance", 30.0);
            mini.addIndex(row);

            LinkedHashMap<String, Arguments> snapshot = mini.getIndices();
            snapshot.get("bob").setValue("balance", 999.0);
            snapshot.clear();
            assertEquals("30.0", mini.getArguments("bob").getValue("balance"));
            assertTrue(mini.hasIndex("bob"));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void miniConsecutiveSetArgumentKeepsBothChanges() throws Exception {
        File directory = Files.createTempDirectory("iconomy-two-sets").toFile();
        try {
            Mini mini = new Mini(directory.getPath(), "accounts.mini");
            mini.addIndex(new Arguments("Bob"));
            mini.setArgument("bob", "balance", 10.0);
            mini.setArgument("bob", "status", 1);
            mini.update();

            Mini reopened = new Mini(directory.getPath(), "accounts.mini");
            assertEquals("10.0", reopened.getArguments("bob").getValue("balance"));
            assertEquals("1", reopened.getArguments("bob").getValue("status"));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void miniAcceptsAnyCollectionAndRekeysAddIndex() throws Exception {
        File directory = Files.createTempDirectory("iconomy-collections").toFile();
        try {
            Mini mini = new Mini(directory.getPath(), "accounts.mini");
            mini.addIndex("Bob", new Arguments("Ann"));
            mini.setArgument("bob", "list", Arrays.asList("a", "b"));
            mini.setArgument("bob", "single", Collections.singletonList("x"));
            mini.update();

            Mini reopened = new Mini(directory.getPath(), "accounts.mini");
            assertTrue(reopened.hasIndex("Bob"));
            assertFalse(reopened.hasIndex("Ann"));
            assertEquals("a,b", reopened.getArguments("bob").getValue("list"));
            assertEquals("x", reopened.getArguments("bob").getValue("single"));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void miniReadFailureDoesNotEraseFile() throws Exception {
        File directory = Files.createTempDirectory("iconomy-read-fail").toFile();
        try {
            assertTrue(new File(directory, "accounts.mini").mkdir());
            try {
                new Mini(directory.getPath(), "accounts.mini");
                fail("Нечитаемый accounts.mini должен останавливать загрузку");
            } catch (IllegalStateException expected) {
                // Корректное поведение: файл не перезаписывается пустой картой.
            }
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void managerWriteToOtherFileKeepsStateAndAppendRefreshesIt() throws Exception {
        File directory = Files.createTempDirectory("iconomy-manager-state").toFile();
        try {
            Manager manager = new Manager(directory.getPath(), "a.mini", true);
            assertTrue(manager.atomicWrite(Arrays.asList("first")));
            assertTrue(manager.write("b.mini", "second"));
            assertEquals(Arrays.asList("first"), manager.getLines());

            assertTrue(manager.append("third"));
            assertEquals(Arrays.asList("first", "third"), manager.getLines());
            assertTrue(manager.write("fourth"));
            assertEquals(Arrays.asList("fourth"), manager.getLines());
            assertTrue(manager.remove("fourth"));
            assertTrue(manager.getLines().isEmpty());
            assertTrue(manager.read());
            assertTrue(manager.getLines().isEmpty());
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void managerRejectsInvalidUtf8() throws Exception {
        File directory = Files.createTempDirectory("iconomy-bad-utf8").toFile();
        try {
            File file = new File(directory, "accounts.mini");
            Files.write(file.toPath(), new byte[] {
                    'B', 'o', 'b', ' ', 'b', 'a', 'l', 'a', 'n', 'c', 'e', ':', '1', '\n',
                    (byte) 0xFF, 'X', '\n'
            });
            Manager manager = new Manager(directory.getPath(), "accounts.mini", false);
            assertFalse(manager.read());
            assertTrue(manager.getLines().isEmpty());
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void argumentsSingleElementArrayAndNullKey() {
        Arguments row = new Arguments("Bob");
        row.setValue("list", "solo");
        assertTrue(Arrays.equals(new String[] { "solo" }, row.getArray("list")));
        row.setValue(null, "ignored");
        assertNull(row.getValue("null"));
    }

    @Test
    public void nbtArrayTagsAndNullStringAreSafe() {
        byte[] bytes = new byte[] { 1, 2 };
        com.iCo.util.nbt.ByteArrayTag byteTag =
                new com.iCo.util.nbt.ByteArrayTag("B", bytes);
        bytes[0] = 9;
        byteTag.getValue()[1] = 9;
        assertEquals(1, byteTag.getValue()[0]);
        assertEquals(2, byteTag.getValue()[1]);

        int[] ints = new int[] { 1, 2 };
        IntArrayTag intTag = new IntArrayTag("I", ints);
        ints[0] = 9;
        intTag.getValue()[1] = 9;
        assertEquals(1, intTag.getValue()[0]);
        assertEquals(2, intTag.getValue()[1]);

        long[] longs = new long[] { 1L, 2L };
        LongArrayTag longTag = new LongArrayTag("L", longs);
        longs[0] = 9L;
        longTag.getValue()[1] = 9L;
        assertEquals(1L, longTag.getValue()[0]);
        assertEquals(2L, longTag.getValue()[1]);
        assertEquals("", new StringTag("S", null).getValue());
    }


    // -----------------------------------------------------------------
    // Седьмой полный аудит (v7.20)
    // -----------------------------------------------------------------

    @Test
    public void parserReportsMatchStateAndRejectsUnknownCommand() {
        Parser parser = new Parser();
        parser.add("/money +name", null);
        parser.add("/money -t|top", null);

        parser.save("/money -t extra");
        parser.parse();
        assertFalse("Лишний аргумент не должен считаться командой", parser.hasMatch());
        assertNull(parser.getHandler());

        parser.save("/money Bob");
        parser.parse();
        assertTrue(parser.hasMatch());
        assertEquals("Bob", parser.getString("name"));
    }

    @Test
    public void parserAddIgnoresMalformedCommand() {
        Parser parser = new Parser();
        parser.add(null, null);
        parser.add("", null);
        parser.add("money +name", null);
        assertEquals(1, parser.getCommands().length);
        assertEquals("money", parser.getCommands()[0]);
    }

    @Test
    public void constantsNumericGettersRejectNonFinite() {
        Constants.Nodes.Balance.setValue(Double.NaN);
        assertEquals(0.0, Constants.Nodes.Balance.getDouble(), 0.0);
        Constants.Nodes.InterestTime.setValue(Double.POSITIVE_INFINITY);
        assertEquals(0L, Constants.Nodes.InterestTime.getLong().longValue());
        Constants.Nodes.InterestMin.setValue(Double.NEGATIVE_INFINITY);
        assertEquals(0, Constants.Nodes.InterestMin.getInteger().intValue());
        Constants.reset();
    }

    @Test
    public void commonCopySkipsZeroLengthReads() throws Exception {
        final byte[] data = "abc".getBytes(Charset.forName("UTF-8"));
        InputStream input = new InputStream() {
            private int position = 0;
            private boolean zeroOnce = true;

            @Override
            public int read() {
                return position >= data.length ? -1 : data[position++] & 0xFF;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) {
                if (zeroOnce) {
                    zeroOnce = false;
                    return 0;
                }
                if (position >= data.length)
                    return -1;
                int count = Math.min(length, data.length - position);
                System.arraycopy(data, position, buffer, offset, count);
                position += count;
                return count;
            }
        };
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertEquals(3L, Common.copy(input, output));
        assertEquals("abc", new String(output.toByteArray(), Charset.forName("UTF-8")));
    }

    @Test
    public void messagingSendIgnoresNullRecipient() {
        Messaging.send((Player) null, "x");
        Messaging.send((CommandSender) null, "x");
        Messaging.save((CommandSender) null);
        Messaging.send("x");
        Messaging.clear();
    }

    @Test
    public void messagingTerminalizeKeepsIncompleteHex() {
        String parsed = Messaging.parse("&x&f&0", true);
        assertTrue("Неполный hex не должен съедать обычный белый цвет",
                parsed.contains("\033[1;37m"));
        assertTrue(parsed.contains("\033[0;0m"));
    }

    @Test
    public void miniReadIgnoresEmptyArgumentKey() throws Exception {
        File directory = Files.createTempDirectory("iconomy-empty-key").toFile();
        try {
            Manager manager = new Manager(directory.getPath(), "accounts.mini", true);
            assertTrue(manager.atomicWrite(Arrays.asList(
                    "Bob :30.0 balance:40.0")));
            Mini mini = new Mini(directory.getPath(), "accounts.mini");
            assertNull(mini.getArguments("bob").getValue(""));
            assertEquals("40.0", mini.getArguments("bob").getValue("balance"));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void miniAndArgumentsIgnoreNullKeys() throws Exception {
        File directory = Files.createTempDirectory("iconomy-null-key").toFile();
        try {
            Mini mini = new Mini(directory.getPath(), "accounts.mini");
            assertFalse(mini.hasIndex(null));
            mini.addIndex(null, new Arguments("Bob"));
            assertEquals(0, mini.getIndices().size());

            Arguments row = new Arguments("Bob");
            row.setValue(null, "ignored");
            assertNull(row.getValue(null));
            assertFalse(row.hasKey(null));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void managerAtomicWriteRejectsNullLines() throws Exception {
        File directory = Files.createTempDirectory("iconomy-null-lines").toFile();
        try {
            Manager manager = new Manager(directory.getPath(), "x.mini", true);
            assertFalse(manager.atomicWrite(null));
        } finally {
            cleanup(directory);
        }
    }

    @Test
    public void queriedAccountNamesAreCaseInsensitive() {
        assertEquals(Arrays.asList("Bob", "ANN"),
                Queried.uniqueAccountNames(Arrays.asList("Bob", "bob", "ANN", "Ann")));
    }

    @Test
    public void transactionSettersNormalizeNonFinite() {
        Transaction tx = new Transaction("test")
                .setGain(Double.NaN)
                .setLoss(null)
                .setSet(Double.POSITIVE_INFINITY)
                .setFromBalance(Double.NEGATIVE_INFINITY)
                .setToBalance(5.0);
        assertEquals(0.0, tx.getGain(), 0.0);
        assertEquals(0.0, tx.getLoss(), 0.0);
        assertEquals(0.0, tx.getSet(), 0.0);
        assertEquals(0.0, tx.getFromBalance(), 0.0);
        assertEquals(5.0, tx.getToBalance(), 0.0);

        Transaction constructed = new Transaction(1L, "test", "a", "b",
                Double.NaN, null, Double.POSITIVE_INFINITY, Double.NaN, Double.NaN);
        assertEquals(0.0, constructed.getFromBalance(), 0.0);
        assertEquals(0.0, constructed.getToBalance(), 0.0);
    }

    @Test
    public void interestDoesNotCreateNegativeBalance() {
        assertTrue(Interest.nonNegativeBalance(10.0, -5.0));
        assertFalse(Interest.nonNegativeBalance(10.0, -20.0));
        assertFalse(Interest.nonNegativeBalance(Double.NaN, 1.0));
    }

    @Test
    public void vaultProxyIdentityUsesProxy() {
        Object proxy = new Object();
        assertTrue(System.identityHashCode(proxy) == VaultBridge.identityHash(proxy));
        assertTrue(VaultBridge.sameProxy(proxy, new Object[] { proxy }));
        assertFalse(VaultBridge.sameProxy(proxy, new Object[] { new Object() }));
        assertFalse(VaultBridge.sameProxy(proxy, null));
    }

    @Test
    public void nbtOutputStreamRejectsInvalidTagTypes() throws Exception {
        Tag unknown = new Tag("unknown") {
            @Override
            public Object getValue() {
                return null;
            }
        };
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        NBTOutputStream out = new NBTOutputStream(first, false);
        try {
            out.writeTag(unknown);
            fail("Неизвестный класс тега должен давать IOException");
        } catch (IOException expected) {
            // Проверяемое исключение вместо IllegalArgumentException.
        } finally {
            out.close();
        }

        ListTag<Tag> badList = new ListTag<Tag>("bad", Tag.class,
                Arrays.<Tag>asList((Tag) new ByteTag("", (byte) 1)));
        ByteArrayOutputStream second = new ByteArrayOutputStream();
        NBTOutputStream listOut = new NBTOutputStream(second, false);
        try {
            listOut.writeTag(badList);
            fail("Абстрактный тип элементов TAG_List должен давать IOException");
        } catch (IOException expected) {
            // Файл игрока не должен портиться unchecked-исключением.
        } finally {
            listOut.close();
        }
    }


    // -----------------------------------------------------------------
    // Локализация генерируемых конфигов (v7.21)
    // -----------------------------------------------------------------

    @Test
    public void configLanguageIsExplicitOptIn() {
        Locale previousLocale = Locale.getDefault();
        String oldCore = System.getProperty("haswellcore.language");
        String oldLegacy = System.getProperty("haswell.language");
        try {
            Locale.setDefault(new Locale("ru", "RU"));
            System.clearProperty("haswellcore.language");
            System.clearProperty("haswell.language");
            assertEquals("en", Common.languageFrom(null, null));
            assertEquals("en", Common.languageFrom("  ", "  "));

            System.setProperty("haswellcore.language", "ru_RU");
            assertEquals("ru", Common.language());
            System.setProperty("haswellcore.language", "en");
            assertEquals("en", Common.language());

            System.clearProperty("haswellcore.language");
            System.setProperty("haswell.language", "ru");
            assertEquals("ru", Common.language());
        } finally {
            if (oldCore == null) System.clearProperty("haswellcore.language");
            else System.setProperty("haswellcore.language", oldCore);
            if (oldLegacy == null) System.clearProperty("haswell.language");
            else System.setProperty("haswell.language", oldLegacy);
            Locale.setDefault(previousLocale);
        }
    }

    @Test
    public void configLanguagePriorityUsesInjectedCoreProperties() {
        // inject.properties, -D и зеркалирование crucible.*/haswell.* ядро
        // выполняет до загрузки плагинов: плагин видит обычные System properties.
        assertEquals("ru", Common.languageFrom("ru", null));
        assertEquals("en", Common.languageFrom("en", "ru"));
        assertEquals("ru", Common.languageFrom(null, "ru_RU"));
        assertEquals("en", Common.languageFrom(null, "en"));
        assertEquals("en", Common.languageFrom(null, null));
    }

    @Test
    public void localizedResourceNamesFollowRuSuffix() {
        String old = System.getProperty("haswellcore.language");
        try {
            System.setProperty("haswellcore.language", "ru");
            assertEquals("Config-ru.yml", Common.localizedResourceName("Config.yml"));
            assertEquals("Template-ru.yml", Common.localizedResourceName("Template.yml"));
            assertEquals("noextension", Common.localizedResourceName("noextension"));
            System.setProperty("haswellcore.language", "en");
            assertEquals("Config.yml", Common.localizedResourceName("Config.yml"));
            assertNull(Common.localizedResourceName(null));
        } finally {
            if (old == null) System.clearProperty("haswellcore.language");
            else System.setProperty("haswellcore.language", old);
        }
    }

    @Test
    public void localizedConfigResourcesKeepYamlValues() throws Exception {
        // Config.yml: переводятся ТОЛЬКО комментарии, настройки идентичны.
        assertEquals(valuesOnly(resourceText("Config.yml")),
                valuesOnly(resourceText("Config-ru.yml")));
    }

    @Test
    public void templateRuMessagesAreLocalized() throws Exception {
        String en = resourceText("Template.yml");
        String ru = resourceText("Template-ru.yml");
        // Ключи, +переменные и цветовые теги обязаны совпасть побуквенно.
        assertEquals(templateKeys(en), templateKeys(ru));
        assertEquals(tokens(en, "\\+[A-Za-z0-9_]+"), tokens(ru, "\\+[A-Za-z0-9_]+"));
        assertEquals(tokens(en, "<[a-z]+>"), tokens(ru, "<[a-z]+>"));

        assertTrue(ru.contains("Ваш счёт сброшен."));
        assertTrue(ru.contains("Баланс: "));
        assertTrue(ru.contains("Самые богатые счета"));
        assertTrue(ru.contains("Недостаточно средств"));
        assertTrue(ru.contains("начислено по процентам."));
        assertFalse(ru.contains("Your account has been reset."));
        assertFalse(ru.contains("Wealthiest Accounts"));
        assertFalse(ru.contains("gained from interest."));
    }

    @Test
    public void configHeadersDoNotUseStaleAuthorOrVersion() throws Exception {
        for (String name : new String[] {"Config.yml", "Config-ru.yml"}) {
            String text = resourceText(name);
            assertFalse(name + ": старая версия", text.contains("iConomy 6.0.8b"));
            assertFalse(name + ": старый автор", text.contains("Nijikokun"));
            assertFalse(name + ": @author", text.contains("@author"));
            assertFalse(name + ": @copyright", text.contains("@copyright"));
            assertFalse(name + ": старый copyright", text.contains("Copyright AniGaiku"));
        }
        assertTrue(resourceText("Config-ru.yml").contains("Конфигурация iConomy"));
        assertTrue(resourceText("Config.yml").contains("iConomy configuration"));
    }

    @Test
    public void extractWritesRussianOrEnglishConfigByProperty() throws Exception {
        File russian = Files.createTempDirectory("iconomy-config-ru").toFile();
        File english = Files.createTempDirectory("iconomy-config-en").toFile();
        File oldDirectory = iConomy.directory;
        String old = System.getProperty("haswellcore.language");
        try {
            System.setProperty("haswellcore.language", "ru");
            iConomy.directory = russian;
            Common.extract("Config.yml", "Template.yml");
            String ruConfig = new String(Files.readAllBytes(
                    new File(russian, "Config.yml").toPath()), Charset.forName("UTF-8"));
            String ruTemplate = new String(Files.readAllBytes(
                    new File(russian, "Template.yml").toPath()), Charset.forName("UTF-8"));
            assertTrue(ruConfig.contains("Русские описания включены"));
            assertTrue(ruConfig.contains("Примечания по настройке"));
            assertFalse(ruConfig.contains("Setup Notes"));
            assertTrue(ruTemplate.contains("Шаблон сообщений"));
            assertFalse(ruTemplate.contains("Messaging Template"));
            assertTrue(ruTemplate.contains("Ваш счёт сброшен."));
            assertTrue(ruTemplate.contains("Баланс: "));
            assertFalse(ruTemplate.contains("Your account has been reset."));
            assertFalse(ruConfig.contains("iConomy 6.0.8b"));
            assertFalse(ruConfig.contains("Nijikokun"));

            System.setProperty("haswellcore.language", "en");
            iConomy.directory = english;
            Common.extract("Config.yml", "Template.yml");
            String enConfig = new String(Files.readAllBytes(
                    new File(english, "Config.yml").toPath()), Charset.forName("UTF-8"));
            String enTemplate = new String(Files.readAllBytes(
                    new File(english, "Template.yml").toPath()), Charset.forName("UTF-8"));
            assertTrue(enConfig.contains("Setup Notes"));
            assertFalse(enConfig.contains("Примечания по настройке"));
            assertFalse(enConfig.contains("iConomy 6.0.8b"));
            assertTrue(enTemplate.contains("Your account has been reset."));
            assertFalse(enTemplate.contains("Ваш счёт сброшен."));
        } finally {
            if (old == null) System.clearProperty("haswellcore.language");
            else System.setProperty("haswellcore.language", old);
            iConomy.directory = oldDirectory;
            cleanup(russian);
            cleanup(english);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void configurationDefaultsSurviveMutableValue() {
        Constants.reset();
        try {
            ((List<String>) Constants.Nodes.Major.getValue()).add("unexpected");
            Constants.reset();
            assertTrue(Constants.Nodes.Major.getStringList().isEmpty());
        } finally {
            Constants.reset();
        }
    }

    @Test
    public void vaultMissingAccountHasBooleanResult() throws Exception {
        java.lang.reflect.Method method = VaultBridge.class.getDeclaredMethod(
                "accountAmount", String.class, Object[].class);
        method.setAccessible(true);
        assertEquals(Boolean.FALSE, method.invoke(null, "has", new Object[] { null }));
        assertEquals(Boolean.FALSE, method.invoke(null, "hasAccount", new Object[] { null }));
        assertEquals(Double.valueOf(0.0), method.invoke(null, "getBalance", new Object[] { null }));
    }

    @Test
    public void checkedBalanceReportsInvalidAndPersistsValidChange() throws Exception {
        File dir = Files.createTempDirectory("iconomy-checked-balance").toFile();
        File previousDir = iConomy.directory;
        Database previousDatabase = iConomy.Database;
        try {
            iConomy.directory = dir;
            iConomy.Database = new Database("MiniDB", "", "", "");
            Queried.reset();
            assertFalse(Queried.setBalanceChecked("alice", Double.NaN));
            assertTrue(Queried.setBalanceChecked("alice", 12.5));
            assertEquals("12.5", new Mini(dir.getPath(), "accounts.mini")
                    .getArguments("alice").getValue("balance"));
        } finally {
            if(iConomy.Database != null) iConomy.Database.close();
            Queried.reset();
            iConomy.Database = previousDatabase;
            iConomy.directory = previousDir;
            cleanup(dir);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void interestSkipsStaleSnapshotsAndReportsOnlyApplied() throws Exception {
        File dir = Files.createTempDirectory("iconomy-interest-cas").toFile();
        File oldDir = iConomy.directory;
        Database oldDatabase = iConomy.Database;
        try {
            iConomy.directory = dir;
            iConomy.Database = new Database("MiniDB", "", "", "");
            Queried.reset();
            assertTrue(Queried.setBalanceChecked("alice", 20.0));
            LinkedHashMap<String, HashMap<String, Object>> updates = new LinkedHashMap<String, HashMap<String, Object>>();
            HashMap<String, Object> data = new HashMap<String, Object>();
            data.put("original", 10.0);
            data.put("balance", 11.0);
            updates.put("alice", data);
            java.lang.reflect.Method apply = Queried.class.getDeclaredMethod("applyInterest", LinkedHashMap.class);
            apply.setAccessible(true);
            assertTrue(((List<String>) apply.invoke(null, updates)).isEmpty());
            assertEquals("20.0", new Mini(dir.getPath(), "accounts.mini").getArguments("alice").getValue("balance"));
            data.put("original", 20.0);
            data.put("balance", 22.0);
            assertEquals(Arrays.asList("alice"), apply.invoke(null, updates));
            assertEquals("22.0", new Mini(dir.getPath(), "accounts.mini").getArguments("alice").getValue("balance"));
        } finally {
            if(iConomy.Database != null) iConomy.Database.close();
            Queried.reset();
            iConomy.Database = oldDatabase;
            iConomy.directory = oldDir;
            cleanup(dir);
        }
    }

    @Test
    public void checkedHoldingsReflectSuccessAndInvalidAmounts() throws Exception {
        File dir = Files.createTempDirectory("iconomy-checked-holdings").toFile();
        File oldDir = iConomy.directory;
        Database oldDatabase = iConomy.Database;
        try {
            iConomy.directory = dir;
            iConomy.Database = new Database("MiniDB", "", "", "");
            Queried.reset();
            com.iCo.system.Holdings holdings = new com.iCo.system.Holdings("alice");
            assertTrue(holdings.setBalanceChecked(10.0));
            assertFalse(holdings.addChecked(Double.NaN));
            assertTrue(holdings.addChecked(2.0));
            assertTrue(holdings.subtractChecked(1.0));
            assertEquals(11.0, holdings.getBalance(), 0.0);
        } finally {
            if(iConomy.Database != null) iConomy.Database.close();
            Queried.reset();
            iConomy.Database = oldDatabase;
            iConomy.directory = oldDir;
            cleanup(dir);
        }
    }

    @Test
    public void nonEmptyEndTagListIsRejected() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NBTOutputStream out = new NBTOutputStream(bytes, false);
        try {
            out.writeTag(new ListTag<com.iCo.util.nbt.EndTag>("bad",
                    com.iCo.util.nbt.EndTag.class,
                    Collections.singletonList(new com.iCo.util.nbt.EndTag())));
            fail("Непустой TAG_End список должен отклоняться");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("TAG_End"));
        } finally {
            out.close();
        }
    }

    @Test
    public void malformedMiniUtf8DoesNotOverwriteOriginal() throws Exception {
        File dir = Files.createTempDirectory("iconomy-invalid-utf8").toFile();
        File file = new File(dir, "accounts.mini");
        byte[] invalid = new byte[] { 'a', (byte) 0xc3, (byte) 0x28, '\n' };
        try {
            Files.write(file.toPath(), invalid);
            try {
                new Mini(dir.getPath(), "accounts.mini");
                fail("Повреждённый UTF-8 должен блокировать загрузку");
            } catch (IllegalStateException expected) { }
            assertTrue(Arrays.equals(invalid, Files.readAllBytes(file.toPath())));
        } finally {
            cleanup(dir);
        }
    }

    @Test
    public void inventoryValidationRejectsUnexpectedTypes() throws Exception {
        java.lang.reflect.Method check = com.iCo.IO.InventoryDB.class
                .getDeclaredMethod("validInventoryTag", Tag.class);
        check.setAccessible(true);
        assertEquals(Boolean.FALSE, check.invoke(null, new Object[] { null }));
        assertEquals(Boolean.FALSE, check.invoke(null, new StringTag("Inventory", "bad")));
        assertEquals(Boolean.FALSE, check.invoke(null, new ListTag<StringTag>("Inventory",
                StringTag.class, Collections.singletonList(new StringTag("", "bad")))));
        assertEquals(Boolean.TRUE, check.invoke(null, new ListTag<CompoundTag>("Inventory",
                CompoundTag.class, Collections.<CompoundTag>emptyList())));
        assertEquals(Boolean.TRUE, check.invoke(null, new ListTag<com.iCo.util.nbt.EndTag>("Inventory",
                com.iCo.util.nbt.EndTag.class, Collections.<com.iCo.util.nbt.EndTag>emptyList())));
    }

    @Test
    public void invalidInventoryDoesNotOverwritePlayerFile() throws Exception {
        File dir = Files.createTempDirectory("iconomy-invalid-inventory").toFile();
        File file = new File(dir, "player.dat");
        byte[] original = new byte[] { 1, 2, 3, 4 };
        try {
            Files.write(file.toPath(), original);
            Map<String, Tag> values = new LinkedHashMap<String, Tag>();
            values.put("Inventory", new StringTag("Inventory", "unexpected"));
            CompoundTag root = new CompoundTag("", values);
            java.lang.reflect.Method write = com.iCo.IO.InventoryDB.class.getDeclaredMethod(
                    "writeBalance", File.class, String.class, CompoundTag.class, Double.TYPE);
            write.setAccessible(true);
            assertEquals(Boolean.FALSE, write.invoke(new com.iCo.IO.InventoryDB(), file, "player", root, 10.0));
            assertTrue(Arrays.equals(original, Files.readAllBytes(file.toPath())));
        } finally {
            cleanup(dir);
        }
    }

    @Test
    public void inventoryCurrencyUsesExactCentsOnlineAndOffline() throws Exception {
        Object major = Constants.Nodes.DatabaseMajorItem.getValue();
        Object minor = Constants.Nodes.DatabaseMinorItem.getValue();
        File dir = Files.createTempDirectory("iconomy-inventory-cents").toFile();
        try {
            Constants.Nodes.DatabaseMajorItem.setValue("GOLD_INGOT");
            Constants.Nodes.DatabaseMinorItem.setValue("IRON_INGOT");
            com.iCo.IO.InventoryDB db = new com.iCo.IO.InventoryDB();
            java.lang.reflect.Method set = db.getClass().getDeclaredMethod("setBalance", org.bukkit.inventory.ItemStack[].class, Double.TYPE);
            java.lang.reflect.Method get = db.getClass().getDeclaredMethod("getBalance", org.bukkit.inventory.ItemStack[].class);
            set.setAccessible(true);
            get.setAccessible(true);
            for(double value : new double[] { 0.01, 0.29, 1.01, 1.15, 12.99 }) {
                org.bukkit.inventory.ItemStack[] slots = new org.bukkit.inventory.ItemStack[36];
                set.invoke(db, slots, value);
                assertEquals(value, ((Double) get.invoke(db, new Object[] { slots })).doubleValue(), 0.00000001);
            }
            org.bukkit.inventory.ItemStack[] slots = new org.bukkit.inventory.ItemStack[36];
            try {
                set.invoke(db, slots, 0.001);
                fail("Доли сотой недопустимы для InventoryDB");
            } catch (java.lang.reflect.InvocationTargetException expected) {
                assertTrue(expected.getCause() instanceof RuntimeException);
            }
            assertNull(slots[0]);
            Constants.Nodes.DatabaseMinorItem.setValue("GOLD_INGOT");
            try {
                set.invoke(db, slots, 0.50);
                fail("Материалы двух номиналов не должны совпадать");
            } catch (java.lang.reflect.InvocationTargetException expected) {
                assertTrue(expected.getCause() instanceof RuntimeException);
            }
            Constants.Nodes.DatabaseMinorItem.setValue("IRON_INGOT");
            Map<String, Tag> values = new LinkedHashMap<String, Tag>();
            values.put("Inventory", new ListTag<CompoundTag>("Inventory", CompoundTag.class, Collections.<CompoundTag>emptyList()));
            File playerFile = new File(dir, "player.dat");
            Files.write(playerFile.toPath(), new byte[] { 1 });
            java.lang.reflect.Method write = db.getClass().getDeclaredMethod("writeBalance", File.class, String.class, CompoundTag.class, Double.TYPE);
            java.lang.reflect.Method readBalance = db.getClass().getDeclaredMethod("nbtBalance", CompoundTag.class);
            write.setAccessible(true);
            readBalance.setAccessible(true);
            assertEquals(Boolean.FALSE, write.invoke(db, playerFile, "player", new CompoundTag("", values), 0.001));
            assertTrue(Arrays.equals(new byte[] { 1 }, Files.readAllBytes(playerFile.toPath())));
            Constants.Nodes.DatabaseMinorItem.setValue("GOLD_INGOT");
            assertEquals(Boolean.FALSE, write.invoke(db, playerFile, "player", new CompoundTag("", values), 0.50));
            assertTrue(Arrays.equals(new byte[] { 1 }, Files.readAllBytes(playerFile.toPath())));
            Constants.Nodes.DatabaseMinorItem.setValue("IRON_INGOT");
            assertEquals(Boolean.TRUE, write.invoke(db, playerFile, "player", new CompoundTag("", values), 1.01));
            NBTInputStream input = new NBTInputStream(Files.newInputStream(playerFile.toPath()));
            try {
                assertEquals(1.01, ((Double) readBalance.invoke(db, input.readTag())).doubleValue(), 0.00000001);
            } finally { input.close(); }
        } finally {
            Constants.Nodes.DatabaseMajorItem.setValue(major);
            Constants.Nodes.DatabaseMinorItem.setValue(minor);
            cleanup(dir);
        }
    }

    @Test
    public void sqlCompareAndSetRejectsStaleBalance() throws Exception {
        Database oldDatabase = iConomy.Database;
        Object oldTable = Constants.Nodes.DatabaseTable.getValue();
        Object oldLogging = Constants.Nodes.Logging.getValue();
        Database testDatabase = null;
        try {
            Constants.Nodes.DatabaseTable.setValue("iConomy");
            Constants.Nodes.Logging.setValue(false);
            testDatabase = new Database("H2DB", "h2:mem:cas_" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1", "sa", "sa");
            iConomy.Database = testDatabase;
            Queried.reset();
            java.sql.Connection connection = testDatabase.getConnection();
            try {
                java.sql.Statement statement = connection.createStatement();
                try {
                    statement.execute("CREATE TABLE iConomy (username VARCHAR(32) PRIMARY KEY, balance DECIMAL(64,2))");
                    statement.execute("INSERT INTO iConomy VALUES ('alice', 10.00)");
                    // Имитируем независимую запись после чтения 10.00.
                    statement.execute("UPDATE iConomy SET balance=15.00 WHERE username='alice'");
                } finally { statement.close(); }
            } finally { connection.close(); }
            assertFalse(Queried.compareAndSetSqlBalance("Alice", 10.0, 12.0));
            assertTrue(Queried.compareAndSetSqlBalance("Alice", 15.0, 17.0));
            connection = testDatabase.getConnection();
            try {
                java.sql.Statement statement = connection.createStatement();
                try {
                    java.sql.ResultSet rows = statement.executeQuery("SELECT balance FROM iConomy WHERE username='alice'");
                    try { assertTrue(rows.next()); assertEquals(17.0, rows.getDouble(1), 0.0); }
                    finally { rows.close(); }
                } finally { statement.close(); }
            } finally { connection.close(); }
            assertFalse(Queried.compareAndSetSqlBalance("missing", 17.0, 20.0));
            assertFalse(Queried.compareAndSetSqlBalance("alice", Double.NaN, 20.0));
            assertTrue(Queried.compareAndSetSqlBalance("alice", 17.0, 50.0));
            final java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(2);
            final java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.atomic.AtomicInteger successes = new java.util.concurrent.atomic.AtomicInteger();
            final java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
            Runnable racer = new Runnable() {
                public void run() {
                    try {
                        ready.countDown();
                        start.await();
                        if(Queried.compareAndSetSqlBalance("alice", 50.0, 51.0))
                            successes.incrementAndGet();
                    } catch (Throwable ex) { failure.compareAndSet(null, ex); }
                }
            };
            Thread first = new Thread(racer);
            Thread second = new Thread(racer);
            first.setDaemon(true); second.setDaemon(true);
            first.start(); second.start();
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            first.join(10000); second.join(10000);
            assertFalse(first.isAlive()); assertFalse(second.isAlive());
            assertNull(failure.get());
            assertEquals(1, successes.get());
        } finally {
            if(testDatabase != null) testDatabase.close();
            iConomy.Database = oldDatabase;
            Constants.Nodes.DatabaseTable.setValue(oldTable);
            Constants.Nodes.Logging.setValue(oldLogging);
            Queried.reset();
        }
    }

    @Test
    public void holdingsSqlMathRejectsStaleSnapshotAndCreatesMissing() throws Exception {
        Database oldDatabase = iConomy.Database;
        Object oldTable = Constants.Nodes.DatabaseTable.getValue();
        Object oldLogging = Constants.Nodes.Logging.getValue();
        Object oldBalance = Constants.Nodes.Balance.getValue();
        Database db = null;
        try {
            Constants.Nodes.DatabaseTable.setValue("iConomy");
            Constants.Nodes.Logging.setValue(false);
            Constants.Nodes.Balance.setValue(30.0);
            db = new Database("H2DB", "h2:mem:math_" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1", "sa", "sa");
            iConomy.Database = db;
            Queried.reset();
            java.sql.Connection c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    st.execute("CREATE TABLE iConomy (username VARCHAR(32) PRIMARY KEY, balance DECIMAL(64,2), status INT, uuid VARCHAR(36))");
                    st.execute("INSERT INTO iConomy VALUES ('alice', 10.00, 0, NULL)");
                } finally { st.close(); }
            } finally { c.close(); }
            com.iCo.system.Holdings alice = new com.iCo.system.Holdings("Alice");
            java.lang.reflect.Method math = alice.getClass().getDeclaredMethod("math", Double.TYPE, Double.TYPE, Double.TYPE, Boolean.TYPE);
            math.setAccessible(true);
            assertEquals(Boolean.FALSE, math.invoke(alice, 1.0, 9.0, 10.0, true));
            assertEquals(10.0, alice.getBalance(), 0.0);
            assertTrue(alice.addChecked(2.0));
            assertTrue(alice.subtractChecked(1.0));
            assertEquals(11.0, alice.getBalance(), 0.0);
            alice.multiply(2.0);
            assertEquals(22.0, alice.getBalance(), 0.0);
            alice.divide(2.0);
            assertEquals(11.0, alice.getBalance(), 0.0);
            com.iCo.system.Holdings bob = new com.iCo.system.Holdings("Bob");
            assertTrue(bob.addChecked(2.0));
            assertEquals(32.0, bob.getBalance(), 0.0);
            // Счёт, созданный после снимка "не существует", не перезаписывается.
            assertEquals(Boolean.FALSE, math.invoke(bob, 1.0, 30.0, 31.0, false));
            assertEquals(32.0, bob.getBalance(), 0.0);
        } finally {
            if(db != null) db.close();
            iConomy.Database = oldDatabase;
            Constants.Nodes.DatabaseTable.setValue(oldTable);
            Constants.Nodes.Logging.setValue(oldLogging);
            Constants.Nodes.Balance.setValue(oldBalance);
            Queried.reset();
        }
    }

    @Test
    public void holdingsSqlSnapshotRejectsInvalidAndAmbiguousReads() throws Exception {
        Database oldDatabase = iConomy.Database;
        Object oldTable = Constants.Nodes.DatabaseTable.getValue();
        Object oldLogging = Constants.Nodes.Logging.getValue();
        Database db = null;
        try {
            Constants.Nodes.DatabaseTable.setValue("iConomy");
            Constants.Nodes.Logging.setValue(false);
            db = new Database("H2DB", "h2:mem:snapshot_" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1", "sa", "sa");
            iConomy.Database = db;
            Queried.reset();
            java.sql.Connection c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    st.execute("CREATE TABLE iConomy (username VARCHAR(32), balance DOUBLE, status INT, uuid VARCHAR(36))");
                    st.execute("INSERT INTO iConomy VALUES ('nullbalance', NULL, 0, NULL), ('duplicate', 10, 0, NULL), ('duplicate', 10, 0, NULL), ('alice', 10, 0, NULL)");
                } finally { st.close(); }
            } finally { c.close(); }
            com.iCo.system.Holdings nullBalance = new com.iCo.system.Holdings("nullbalance");
            com.iCo.system.Holdings duplicate = new com.iCo.system.Holdings("duplicate");
            assertFalse(nullBalance.addChecked(1.0));
            assertFalse(duplicate.addChecked(1.0));
            c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    java.sql.ResultSet rows = st.executeQuery("SELECT COUNT(*) FROM iConomy WHERE username='duplicate' AND balance=10");
                    try { assertTrue(rows.next()); assertEquals(2, rows.getInt(1)); }
                    finally { rows.close(); }
                    st.execute("CREATE TABLE broken (username VARCHAR(32), wrong_balance DOUBLE)");
                    st.execute("INSERT INTO broken VALUES ('alice', 10)");
                } finally { st.close(); }
            } finally { c.close(); }
            Constants.Nodes.DatabaseTable.setValue("broken");
            assertFalse(new com.iCo.system.Holdings("alice").addChecked(1.0));
            c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    java.sql.ResultSet rows = st.executeQuery("SELECT wrong_balance FROM broken WHERE username='alice'");
                    try { assertTrue(rows.next()); assertEquals(10.0, rows.getDouble(1), 0.0); }
                    finally { rows.close(); }
                } finally { st.close(); }
            } finally { c.close(); }
        } finally {
            if(db != null) db.close();
            iConomy.Database = oldDatabase;
            Constants.Nodes.DatabaseTable.setValue(oldTable);
            Constants.Nodes.Logging.setValue(oldLogging);
            Queried.reset();
        }
    }

    @Test
    public void vaultAndTransfersRejectInvalidSqlSnapshots() throws Exception {
        Database oldDatabase = iConomy.Database;
        Object oldTable = Constants.Nodes.DatabaseTable.getValue();
        Object oldLogging = Constants.Nodes.Logging.getValue();
        Object oldBalance = Constants.Nodes.Balance.getValue();
        Database db = null;
        try {
            Constants.Nodes.DatabaseTable.setValue("iConomy");
            Constants.Nodes.Logging.setValue(false);
            Constants.Nodes.Balance.setValue(20.0);
            db = new Database("H2DB", "h2:mem:vaulttransfer_" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1", "sa", "sa");
            iConomy.Database = db;
            Queried.reset();
            java.sql.Connection c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    st.execute("CREATE TABLE iConomy (username VARCHAR(32), balance DOUBLE, status INT, uuid VARCHAR(36))");
                    st.execute("INSERT INTO iConomy VALUES ('alice', 30, 0, NULL), ('bob', 10, 0, NULL), ('duplicate', 20, 0, NULL), ('duplicate', 20, 0, NULL), ('bad', NULL, 0, NULL)");
                    st.execute("CREATE TABLE broken (username VARCHAR(32), wrong_balance DOUBLE)");
                    st.execute("INSERT INTO broken VALUES ('alice', 20)");
                } finally { st.close(); }
            } finally { c.close(); }
            java.lang.reflect.Method vault = VaultBridge.class.getDeclaredMethod("depositOrWithdraw", String.class, Object[].class, Class.class);
            vault.setAccessible(true);
            Class<?> response = net.milkbowl.vault.economy.EconomyResponse.class;
            net.milkbowl.vault.economy.EconomyResponse result;
            result = (net.milkbowl.vault.economy.EconomyResponse) vault.invoke(null, "depositPlayer", new Object[] { "duplicate", 2.0 }, response);
            assertEquals(net.milkbowl.vault.economy.EconomyResponse.ResponseType.FAILURE, result.type);
            result = (net.milkbowl.vault.economy.EconomyResponse) vault.invoke(null, "withdrawPlayer", new Object[] { "bad", 2.0 }, response);
            assertEquals(net.milkbowl.vault.economy.EconomyResponse.ResponseType.FAILURE, result.type);
            assertFalse(Queried.transfer("alice", "duplicate", 2.0));
            assertFalse(Queried.transfer("bad", "bob", 2.0));
            assertFalse(Queried.transfer("missing", "bob", 2.0));
            result = (net.milkbowl.vault.economy.EconomyResponse) vault.invoke(null, "withdrawPlayer", new Object[] { "alice", 5.0 }, response);
            assertEquals(net.milkbowl.vault.economy.EconomyResponse.ResponseType.SUCCESS, result.type);
            assertEquals(25.0, result.balance, 0.0);
            assertTrue(Queried.transfer("alice", "bob", 3.0));
            assertEquals(22.0, new com.iCo.system.Holdings("alice").getBalance(), 0.0);
            assertEquals(13.0, new com.iCo.system.Holdings("bob").getBalance(), 0.0);
            result = (net.milkbowl.vault.economy.EconomyResponse) vault.invoke(null, "depositPlayer", new Object[] { "newuser", 2.0 }, response);
            assertEquals(net.milkbowl.vault.economy.EconomyResponse.ResponseType.SUCCESS, result.type);
            assertEquals(22.0, result.balance, 0.0);
            Constants.Nodes.DatabaseTable.setValue("broken");
            result = (net.milkbowl.vault.economy.EconomyResponse) vault.invoke(null, "depositPlayer", new Object[] { "alice", 2.0 }, response);
            assertEquals(net.milkbowl.vault.economy.EconomyResponse.ResponseType.FAILURE, result.type);
            assertFalse(Queried.transfer("alice", "bob", 2.0));
            c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    java.sql.ResultSet rows = st.executeQuery("SELECT COUNT(*) FROM iConomy WHERE username='duplicate' AND balance=20");
                    try { assertTrue(rows.next()); assertEquals(2, rows.getInt(1)); }
                    finally { rows.close(); }
                } finally { st.close(); }
            } finally { c.close(); }
        } finally {
            if(db != null) db.close();
            iConomy.Database = oldDatabase;
            Constants.Nodes.DatabaseTable.setValue(oldTable);
            Constants.Nodes.Logging.setValue(oldLogging);
            Constants.Nodes.Balance.setValue(oldBalance);
            Queried.reset();
        }
    }

    @Test
    public void orbDbRejectsUnrepresentableBalancesBeforeTransfer() throws Exception {
        final int[] experience = { 10, 0 };
        final int[] writes = { 0 };
        final int[] fault = { 0 };
        final int[] reads = { 0 };
        final org.bukkit.entity.Player[] players = new org.bukkit.entity.Player[2];
        for(int i = 0; i < players.length; i++) {
            final int index = i;
            players[i] = (org.bukkit.entity.Player) java.lang.reflect.Proxy.newProxyInstance(
                org.bukkit.entity.Player.class.getClassLoader(), new Class<?>[] { org.bukkit.entity.Player.class },
                new java.lang.reflect.InvocationHandler() {
                    public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
                        String name = method.getName();
                        if(name.equals("getName")) return index == 0 ? "alice" : "bob";
                        if(name.equals("getTotalExperience")) {
                            if(fault[0] == 5 && index == 0 && ++reads[0] == 2)
                                experience[1] = 50;
                            return Integer.valueOf(experience[index]);
                        }
                        if(name.equals("setTotalExperience")) {
                            int value = ((Integer) args[0]).intValue();
                            if(fault[0] == 1 && index == 0) {
                                fault[0] = 0;
                                experience[1] = 50;
                                throw new IllegalStateException("debit failed");
                            }
                            if(fault[0] == 4 && index == 0) {
                                fault[0] = 0;
                                throw new IllegalStateException("rollback failed");
                            }
                            experience[index] = value; writes[0]++;
                            if((fault[0] == 2 || fault[0] == 3) && index == 1) {
                                fault[0] = fault[0] == 3 ? 4 : 0;
                                throw new IllegalStateException("credit partially failed");
                            }
                            return null;
                        }
                        if(name.equals("setExp")) return null;
                        if(method.getReturnType() == Boolean.TYPE) return Boolean.FALSE;
                        if(method.getReturnType() == Integer.TYPE) return Integer.valueOf(0);
                        if(method.getReturnType() == Float.TYPE) return Float.valueOf(0);
                        if(method.getReturnType() == Double.TYPE) return Double.valueOf(0);
                        if(method.getReturnType() == Long.TYPE) return Long.valueOf(0);
                        return null;
                    }
                });
        }
        org.bukkit.Server oldServer = iConomy.Server;
        Database oldDatabase = iConomy.Database;
        File oldDirectory = iConomy.directory;
        Object oldLogging = Constants.Nodes.Logging.getValue();
        File dir = Files.createTempDirectory("iconomy-orb-exact").toFile();
        try {
            iConomy.Server = (org.bukkit.Server) java.lang.reflect.Proxy.newProxyInstance(
                org.bukkit.Server.class.getClassLoader(), new Class<?>[] { org.bukkit.Server.class },
                new java.lang.reflect.InvocationHandler() {
                    public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
                        if(method.getName().equals("getPlayer") && args != null && args.length == 1) {
                            if("alice".equalsIgnoreCase(String.valueOf(args[0]))) return players[0];
                            if("bob".equalsIgnoreCase(String.valueOf(args[0]))) return players[1];
                        }
                        if(method.getReturnType() == Boolean.TYPE) return Boolean.FALSE;
                        if(method.getReturnType() == Integer.TYPE) return Integer.valueOf(0);
                        if(method.getReturnType() == Long.TYPE) return Long.valueOf(0);
                        return null;
                    }
                });
            iConomy.directory = dir;
            Constants.Nodes.Logging.setValue(false);
            iConomy.Database = new Database("OrbDB", "", "", "");
            Queried.reset();
            com.iCo.system.Holdings alice = new com.iCo.system.Holdings("alice");
            assertFalse(alice.setBalanceChecked(10.5));
            assertFalse(alice.setBalanceChecked(-1.0));
            assertFalse(alice.setBalanceChecked(((double) Integer.MAX_VALUE) + 1.0));
            assertEquals(0, writes[0]);
            assertFalse(Queried.transfer("alice", "bob", 0.5));
            assertEquals(0, writes[0]);
            assertEquals(10, experience[0]); assertEquals(0, experience[1]);
            assertTrue(Queried.transfer("alice", "bob", 2.0));
            assertEquals(8, experience[0]); assertEquals(2, experience[1]);
            // Изменение получателя между снимком и записью не перезаписывается.
            fault[0] = 5; reads[0] = 0;
            int writesBefore = writes[0];
            assertFalse(Queried.transfer("alice", "bob", 1.0));
            assertEquals(writesBefore, writes[0]);
            assertEquals(8, experience[0]); assertEquals(50, experience[1]);
            fault[0] = 0; experience[1] = 2;
            // При отказе первой записи другая сторона не должна откатываться.
            fault[0] = 1;
            assertFalse(Queried.transfer("alice", "bob", 1.0));
            assertEquals(8, experience[0]); assertEquals(50, experience[1]);
            experience[1] = 2;
            // Частично применённая вторая запись и списание восстанавливаются.
            fault[0] = 2;
            assertFalse(Queried.transfer("alice", "bob", 1.0));
            assertEquals(8, experience[0]); assertEquals(2, experience[1]);
            // Сбой начисления одному счёту не прерывает весь пакет.
            LinkedHashMap<String, HashMap<String, Object>> interest = new LinkedHashMap<String, HashMap<String, Object>>();
            HashMap<String, Object> firstInterest = new HashMap<String, Object>();
            firstInterest.put("original", 8.0); firstInterest.put("balance", 9.0);
            HashMap<String, Object> secondInterest = new HashMap<String, Object>();
            secondInterest.put("original", 50.0); secondInterest.put("balance", 51.0);
            interest.put("alice", firstInterest); interest.put("bob", secondInterest);
            java.lang.reflect.Method apply = Queried.class.getDeclaredMethod("applyInterest", LinkedHashMap.class);
            apply.setAccessible(true);
            fault[0] = 1;
            assertEquals(Arrays.asList("bob"), apply.invoke(null, interest));
            assertEquals(8, experience[0]); assertEquals(51, experience[1]);
            experience[1] = 2;
            // Отказ одного отката не должен мешать попытке отката другого.
            fault[0] = 3;
            assertFalse(Queried.transfer("alice", "bob", 1.0));
            assertEquals(7, experience[0]); assertEquals(2, experience[1]);
            assertTrue(alice.setBalanceChecked((double) Integer.MAX_VALUE));
            assertEquals(Integer.MAX_VALUE, experience[0]);
            com.iCo.system.Accounts accounts = new com.iCo.system.Accounts();
            assertFalse(accounts.create("offline-fraction", 1.5));
            assertFalse(accounts.exists("offline-fraction"));
            assertTrue(accounts.create("offline-valid", 3.0));
            assertFalse(new com.iCo.system.Holdings("offline-valid").setBalanceChecked(3.5));
            assertEquals(3.0, new com.iCo.system.Holdings("offline-valid").getBalance(), 0.0);
        } finally {
            if(iConomy.Database != null) iConomy.Database.close();
            Queried.reset();
            iConomy.Server = oldServer;
            iConomy.Database = oldDatabase;
            iConomy.directory = oldDirectory;
            Constants.Nodes.Logging.setValue(oldLogging);
            cleanup(dir);
        }
    }

    @Test
    public void inventoryMoneyOperationsRejectUnreadableSnapshots() throws Exception {
        final File worldDir = Files.createTempDirectory("iconomy-inventory-read").toFile();
        final File playersDir = new File(worldDir, "players");
        assertTrue(playersDir.mkdir());
        final org.bukkit.World world = (org.bukkit.World) java.lang.reflect.Proxy.newProxyInstance(
            org.bukkit.World.class.getClassLoader(), new Class<?>[] { org.bukkit.World.class },
            new java.lang.reflect.InvocationHandler() {
                public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
                    if(method.getName().equals("getWorldFolder")) return worldDir;
                    if(method.getReturnType() == Boolean.TYPE) return Boolean.FALSE;
                    if(method.getReturnType() == Integer.TYPE) return Integer.valueOf(0);
                    if(method.getReturnType() == Long.TYPE) return Long.valueOf(0);
                    if(method.getReturnType() == Float.TYPE) return Float.valueOf(0);
                    if(method.getReturnType() == Double.TYPE) return Double.valueOf(0);
                    return null;
                }
            });
        org.bukkit.Server oldServer = iConomy.Server;
        Database oldDatabase = iConomy.Database;
        File oldDirectory = iConomy.directory;
        Object oldLogging = Constants.Nodes.Logging.getValue();
        Object oldBalance = Constants.Nodes.Balance.getValue();
        Object oldMajor = Constants.Nodes.DatabaseMajorItem.getValue();
        Object oldMinor = Constants.Nodes.DatabaseMinorItem.getValue();
        try {
            iConomy.Server = (org.bukkit.Server) java.lang.reflect.Proxy.newProxyInstance(
                org.bukkit.Server.class.getClassLoader(), new Class<?>[] { org.bukkit.Server.class },
                new java.lang.reflect.InvocationHandler() {
                    public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
                        if(method.getName().equals("getWorlds")) return Collections.singletonList(world);
                        if(method.getReturnType() == Boolean.TYPE) return Boolean.FALSE;
                        if(method.getReturnType() == Integer.TYPE) return Integer.valueOf(0);
                        if(method.getReturnType() == Long.TYPE) return Long.valueOf(0);
                        return null;
                    }
                });
            iConomy.directory = worldDir;
            Constants.Nodes.Logging.setValue(false);
            Constants.Nodes.Balance.setValue(20.0);
            Constants.Nodes.DatabaseMajorItem.setValue("GOLD_INGOT");
            Constants.Nodes.DatabaseMinorItem.setValue("IRON_INGOT");
            iConomy.Database = new Database("InventoryDB", "", "", "");
            Queried.reset();
            File alice = new File(playersDir, "alice.dat");
            File bob = new File(playersDir, "bob.dat");
            Map<String, Tag> values = new LinkedHashMap<String, Tag>();
            values.put("Inventory", new ListTag<CompoundTag>("Inventory", CompoundTag.class, Collections.<CompoundTag>emptyList()));
            NBTOutputStream output = new NBTOutputStream(Files.newOutputStream(alice.toPath()));
            try { output.writeTag(new CompoundTag("", values)); } finally { output.close(); }
            byte[] broken = new byte[] { 1, 2, 3, 4 };
            Files.write(bob.toPath(), broken);
            com.iCo.IO.InventoryDB inventory = iConomy.Database.getInventoryDatabase();
            assertTrue(inventory.setBalance("alice", 10.0));
            assertNull(inventory.getBalanceChecked("bob"));
            assertEquals(20.0, inventory.getBalance("bob"), 0.0); // прежний публичный API
            byte[] aliceBefore = Files.readAllBytes(alice.toPath());
            assertFalse(Queried.transfer("alice", "bob", 1.0));
            assertFalse(Queried.transfer("bob", "alice", 1.0));
            assertFalse(new com.iCo.system.Holdings("bob").addChecked(1.0));
            LinkedHashMap<String, HashMap<String, Object>> interest = new LinkedHashMap<String, HashMap<String, Object>>();
            HashMap<String, Object> interestData = new HashMap<String, Object>();
            interestData.put("original", 20.0); interestData.put("balance", 21.0);
            interest.put("bob", interestData);
            java.lang.reflect.Method apply = Queried.class.getDeclaredMethod("applyInterest", LinkedHashMap.class);
            apply.setAccessible(true);
            assertEquals(Collections.emptyList(), apply.invoke(null, interest));
            java.lang.reflect.Method vault = VaultBridge.class.getDeclaredMethod("depositOrWithdraw", String.class, Object[].class, Class.class);
            vault.setAccessible(true);
            net.milkbowl.vault.economy.EconomyResponse result = (net.milkbowl.vault.economy.EconomyResponse)
                vault.invoke(null, "depositPlayer", new Object[] { "bob", 1.0 }, net.milkbowl.vault.economy.EconomyResponse.class);
            assertEquals(net.milkbowl.vault.economy.EconomyResponse.ResponseType.FAILURE, result.type);
            assertTrue(Arrays.equals(aliceBefore, Files.readAllBytes(alice.toPath())));
            assertTrue(Arrays.equals(broken, Files.readAllBytes(bob.toPath())));
            values.put("Inventory", new StringTag("Inventory", "bad"));
            output = new NBTOutputStream(Files.newOutputStream(bob.toPath()));
            try { output.writeTag(new CompoundTag("", values)); } finally { output.close(); }
            assertNull(inventory.getBalanceChecked("bob"));
            // Валютный стак без Count и два предмета в одном основном слоте
            // нельзя считать нулём или перезаписывать при сохранении.
            Map<String, Tag> currency = new LinkedHashMap<String, Tag>();
            currency.put("id", new com.iCo.util.nbt.ShortTag("id", (short) 266));
            currency.put("Slot", new ByteTag("Slot", (byte) 0));
            CompoundTag missingCount = new CompoundTag("", currency);
            currency.put("Count", new ByteTag("Count", (byte) 1));
            CompoundTag goodItem = new CompoundTag("", currency);
            currency.put("Count", new ByteTag("Count", (byte) 0));
            CompoundTag zeroCount = new CompoundTag("", currency);
            currency.put("Count", new ByteTag("Count", (byte) 65));
            CompoundTag oversized = new CompoundTag("", currency);
            Map<String, Tag> unknownSlot = new LinkedHashMap<String, Tag>();
            unknownSlot.put("id", new StringTag("id", "mod:unknown"));
            CompoundTag noSlot = new CompoundTag("", unknownSlot);
            List<List<CompoundTag>> invalidInventories = Arrays.asList(
                Arrays.asList(missingCount), Arrays.asList(zeroCount), Arrays.asList(oversized),
                Arrays.asList(noSlot), Arrays.asList(goodItem, goodItem));
            for(List<CompoundTag> invalid : invalidInventories) {
                values.put("Inventory", new ListTag<CompoundTag>("Inventory", CompoundTag.class, invalid));
                output = new NBTOutputStream(Files.newOutputStream(bob.toPath()));
                try { output.writeTag(new CompoundTag("", values)); } finally { output.close(); }
                byte[] original = Files.readAllBytes(bob.toPath());
                assertNull(inventory.getBalanceChecked("bob"));
                assertFalse(inventory.setBalance("bob", 3.0));
                assertFalse(Queried.transfer("alice", "bob", 1.0));
                assertTrue(Arrays.equals(original, Files.readAllBytes(bob.toPath())));
                assertTrue(Arrays.equals(aliceBefore, Files.readAllBytes(alice.toPath())));
            }
            // Два Inventory в одном compound раньше молча схлопывались в один.
            java.io.DataOutputStream duplicateNbt = new java.io.DataOutputStream(
                new java.util.zip.GZIPOutputStream(Files.newOutputStream(bob.toPath())));
            try {
                duplicateNbt.writeByte(NBTConstants.TYPE_COMPOUND); duplicateNbt.writeShort(0);
                for(int n = 0; n < 2; n++) {
                    duplicateNbt.writeByte(NBTConstants.TYPE_LIST); duplicateNbt.writeShort(9);
                    duplicateNbt.write("Inventory".getBytes("UTF-8"));
                    duplicateNbt.writeByte(NBTConstants.TYPE_COMPOUND); duplicateNbt.writeInt(0);
                }
                duplicateNbt.writeByte(NBTConstants.TYPE_END);
            } finally { duplicateNbt.close(); }
            byte[] duplicateBytes = Files.readAllBytes(bob.toPath());
            assertNull(inventory.getBalanceChecked("bob"));
            assertFalse(inventory.setBalance("bob", 1.0));
            assertFalse(Queried.transfer("alice", "bob", 1.0));
            assertTrue(Arrays.equals(duplicateBytes, Files.readAllBytes(bob.toPath())));
            assertTrue(Arrays.equals(aliceBefore, Files.readAllBytes(alice.toPath())));
            values.put("Inventory", new ListTag<CompoundTag>("Inventory", CompoundTag.class, Collections.<CompoundTag>emptyList()));
            output = new NBTOutputStream(Files.newOutputStream(bob.toPath()));
            try { output.writeTag(new CompoundTag("", values)); } finally { output.close(); }
            assertEquals(0.0, inventory.getBalanceChecked("bob").doubleValue(), 0.0);
            assertTrue(Queried.transfer("alice", "bob", 1.0));
            assertEquals(9.0, inventory.getBalanceChecked("alice").doubleValue(), 0.0);
            assertEquals(1.0, inventory.getBalanceChecked("bob").doubleValue(), 0.0);
            Constants.Nodes.DatabaseMinorItem.setValue("GOLD_INGOT");
            assertNull(inventory.getBalanceChecked("alice"));
            assertFalse(new com.iCo.system.Holdings("alice").addChecked(1.0));
            Constants.Nodes.DatabaseMinorItem.setValue("IRON_INGOT");
            Constants.Nodes.DatabaseMajorItem.setValue("NOT_A_REAL_CURRENCY_ITEM");
            byte[] beforeBadConfig = Files.readAllBytes(alice.toPath());
            assertNull(inventory.getBalanceChecked("alice"));
            assertFalse(inventory.setBalance("alice", 1.0));
            assertTrue(Arrays.equals(beforeBadConfig, Files.readAllBytes(alice.toPath())));
        } finally {
            if(iConomy.Database != null) iConomy.Database.close();
            Queried.reset();
            iConomy.Server = oldServer;
            iConomy.Database = oldDatabase;
            iConomy.directory = oldDirectory;
            Constants.Nodes.Logging.setValue(oldLogging);
            Constants.Nodes.Balance.setValue(oldBalance);
            Constants.Nodes.DatabaseMajorItem.setValue(oldMajor);
            Constants.Nodes.DatabaseMinorItem.setValue(oldMinor);
            cleanup(worldDir);
        }
    }

    @Test
    public void sqlInterestSkipsDuplicateNullAndStaleBalances() throws Exception {
        Database oldDatabase = iConomy.Database;
        Object oldTable = Constants.Nodes.DatabaseTable.getValue();
        Object oldLogging = Constants.Nodes.Logging.getValue();
        Object oldOnline = Constants.Nodes.InterestOnline.getValue();
        Object oldPercentage = Constants.Nodes.InterestPercentage.getValue();
        Object oldCutoff = Constants.Nodes.InterestCutoff.getValue();
        Object oldAnnounce = Constants.Nodes.InterestAnnounce.getValue();
        Database db = null;
        try {
            Constants.Nodes.DatabaseTable.setValue("iConomy");
            Constants.Nodes.Logging.setValue(false);
            Constants.Nodes.InterestOnline.setValue(false);
            Constants.Nodes.InterestPercentage.setValue(10.0);
            Constants.Nodes.InterestCutoff.setValue(0.0);
            Constants.Nodes.InterestAnnounce.setValue(false);
            db = new Database("H2DB", "h2:mem:interest_" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1", "sa", "sa");
            iConomy.Database = db;
            Queried.reset();
            java.sql.Connection c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    st.execute("CREATE TABLE iConomy (username VARCHAR(32), balance DOUBLE, status INT, uuid VARCHAR(36))");
                    st.execute("INSERT INTO iConomy VALUES ('duplicate', 10, 0, NULL), ('duplicate', 10, 0, NULL), ('nullbalance', NULL, 0, NULL), ('alice', 10, 0, NULL), ('stale', 15, 0, NULL)");
                } finally { st.close(); }
            } finally { c.close(); }
            LinkedHashMap<String, HashMap<String, Object>> updates = new LinkedHashMap<String, HashMap<String, Object>>();
            for(String name : new String[] { "duplicate", "nullbalance", "stale", "alice" }) {
                HashMap<String, Object> data = new HashMap<String, Object>();
                data.put("original", 10.0); data.put("balance", 11.0); updates.put(name, data);
            }
            java.lang.reflect.Method apply = Queried.class.getDeclaredMethod("applyInterest", LinkedHashMap.class);
            apply.setAccessible(true);
            assertEquals(Arrays.asList("alice"), apply.invoke(null, updates));
            c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    java.sql.ResultSet rows = st.executeQuery("SELECT COUNT(*) FROM iConomy WHERE username='duplicate' AND balance=10");
                    try { assertTrue(rows.next()); assertEquals(2, rows.getInt(1)); } finally { rows.close(); }
                } finally { st.close(); }
            } finally { c.close(); }
            new Interest(".").run();
            assertEquals(12.1, new com.iCo.system.Holdings("alice").getBalance(), 0.0000001);
            assertEquals(16.5, new com.iCo.system.Holdings("stale").getBalance(), 0.0000001);
            c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    java.sql.ResultSet rows = st.executeQuery("SELECT COUNT(*) FROM iConomy WHERE username='duplicate' AND balance=10");
                    try { assertTrue(rows.next()); assertEquals(2, rows.getInt(1)); } finally { rows.close(); }
                } finally { st.close(); }
            } finally { c.close(); }
        } finally {
            if(db != null) db.close();
            iConomy.Database = oldDatabase;
            Constants.Nodes.DatabaseTable.setValue(oldTable);
            Constants.Nodes.Logging.setValue(oldLogging);
            Constants.Nodes.InterestOnline.setValue(oldOnline);
            Constants.Nodes.InterestPercentage.setValue(oldPercentage);
            Constants.Nodes.InterestCutoff.setValue(oldCutoff);
            Constants.Nodes.InterestAnnounce.setValue(oldAnnounce);
            Queried.reset();
        }
    }

    @Test
    public void sqlBalanceWritesRejectDuplicateAccountsWithoutMutation() throws Exception {
        Database oldDatabase = iConomy.Database;
        Object oldTable = Constants.Nodes.DatabaseTable.getValue();
        Object oldLogging = Constants.Nodes.Logging.getValue();
        Database db = null;
        try {
            Constants.Nodes.DatabaseTable.setValue("iConomy");
            Constants.Nodes.Logging.setValue(false);
            db = new Database("H2DB", "h2:mem:singlebalance_" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1", "sa", "sa");
            iConomy.Database = db;
            Queried.reset();
            java.sql.Connection c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    st.execute("CREATE TABLE iConomy (username VARCHAR(32), balance DOUBLE, status INT, uuid VARCHAR(36))");
                    st.execute("INSERT INTO iConomy VALUES ('equal', 10, 0, NULL), ('equal', 10, 0, NULL), ('different', 10, 0, NULL), ('different', 15, 0, NULL), ('alice', 10, 0, NULL), ('nullbalance', NULL, 0, NULL)");
                } finally { st.close(); }
            } finally { c.close(); }
            assertFalse(Queried.compareAndSetSqlBalance("equal", 10.0, 99.0));
            assertFalse(Queried.compareAndSetSqlBalance("different", 10.0, 99.0));
            assertFalse(Queried.setBalanceChecked("equal", 99.0));
            assertFalse(Queried.setBalanceChecked("different", 99.0));
            assertFalse(Queried.compareAndSetSqlBalance("alice", 9.0, 20.0));
            assertTrue(Queried.compareAndSetSqlBalance("alice", 10.0, 20.0));
            assertTrue(Queried.setBalanceChecked("alice", 25.0));
            // Явная установка может исправить NULL, в отличие от арифметики по снимку.
            assertTrue(Queried.setBalanceChecked("nullbalance", 5.0));
            c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    java.sql.ResultSet rows = st.executeQuery("SELECT COUNT(*) FROM iConomy WHERE (username='equal' AND balance=10) OR (username='different' AND balance IN (10,15))");
                    try { assertTrue(rows.next()); assertEquals(4, rows.getInt(1)); } finally { rows.close(); }
                    rows = st.executeQuery("SELECT balance FROM iConomy WHERE username='alice'");
                    try { assertTrue(rows.next()); assertEquals(25.0, rows.getDouble(1), 0.0); } finally { rows.close(); }
                    rows = st.executeQuery("SELECT balance FROM iConomy WHERE username='nullbalance'");
                    try { assertTrue(rows.next()); assertEquals(5.0, rows.getDouble(1), 0.0); } finally { rows.close(); }
                } finally { st.close(); }
            } finally { c.close(); }
        } finally {
            if(db != null) db.close();
            iConomy.Database = oldDatabase;
            Constants.Nodes.DatabaseTable.setValue(oldTable);
            Constants.Nodes.Logging.setValue(oldLogging);
            Queried.reset();
        }
    }

    @Test
    public void sqlRemovalAndStatusRejectDuplicatesAndReportFailures() throws Exception {
        Database oldDatabase = iConomy.Database;
        Object oldTable = Constants.Nodes.DatabaseTable.getValue();
        Database db = null;
        try {
            Constants.Nodes.DatabaseTable.setValue("iConomy");
            db = new Database("H2DB", "h2:mem:statusremove_" + UUID.randomUUID().toString().replace("-", "") + ";DB_CLOSE_DELAY=-1", "sa", "sa");
            iConomy.Database = db;
            Queried.reset();
            java.sql.Connection c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    st.execute("CREATE TABLE iConomy (username VARCHAR(32), balance DOUBLE, status INT, uuid VARCHAR(36))");
                    st.execute("INSERT INTO iConomy VALUES ('duplicate', 10, 0, NULL), ('duplicate', 20, 0, NULL), ('alice', 30, 0, NULL), ('bob', 40, 0, NULL)");
                    st.execute("CREATE TABLE broken (username VARCHAR(32), balance DOUBLE)");
                    st.execute("INSERT INTO broken VALUES ('alice', 30)");
                } finally { st.close(); }
            } finally { c.close(); }
            Account duplicate = new Account("duplicate");
            assertFalse(duplicate.setStatusChecked(1));
            assertFalse(duplicate.remove());
            c = db.getConnection();
            try {
                java.sql.Statement st = c.createStatement();
                try {
                    java.sql.ResultSet rows = st.executeQuery("SELECT COUNT(*) FROM iConomy WHERE username='duplicate' AND status=0");
                    try { assertTrue(rows.next()); assertEquals(2, rows.getInt(1)); } finally { rows.close(); }
                } finally { st.close(); }
            } finally { c.close(); }
            Account alice = new Account("alice");
            assertTrue(alice.setStatusChecked(1));
            assertEquals(1, alice.getStatus().intValue());
            alice.setStatus(0); // старый void API остаётся рабочим
            assertEquals(0, alice.getStatus().intValue());
            assertFalse(new Account("missing").setStatusChecked(1));
            assertFalse(new Account("missing").remove());
            assertTrue(new Account("bob").remove());
            assertFalse(new com.iCo.system.Accounts().exists("bob"));
            Constants.Nodes.DatabaseTable.setValue("broken");
            assertFalse(alice.setStatusChecked(1));
            assertTrue(new com.iCo.system.Accounts().exists("alice"));
        } finally {
            if(db != null) db.close();
            iConomy.Database = oldDatabase;
            Constants.Nodes.DatabaseTable.setValue(oldTable);
            Queried.reset();
        }
    }

    @Test
    public void nbtRejectsDuplicateCompoundKeys() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        java.io.DataOutputStream data = new java.io.DataOutputStream(bytes);
        data.writeByte(NBTConstants.TYPE_COMPOUND); data.writeShort(0);
        for(int i = 0; i < 2; i++) {
            data.writeByte(NBTConstants.TYPE_INT); data.writeShort(1); data.writeByte('x'); data.writeInt(i);
        }
        data.writeByte(NBTConstants.TYPE_END); data.close();
        NBTInputStream input = new NBTInputStream(new ByteArrayInputStream(bytes.toByteArray()), false);
        try {
            input.readTag();
            fail("Повторяющийся ключ compound должен приводить к отказу");
        } catch(IOException expected) {
            assertTrue(expected.getMessage().contains("Duplicate NBT compound key"));
        } finally { input.close(); }
    }

    @Test
    public void nbtRejectsExcessiveListAndArrayBeforeAllocation() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        java.io.DataOutputStream data = new java.io.DataOutputStream(bytes);
        data.writeByte(NBTConstants.TYPE_LIST); data.writeShort(0);
        data.writeByte(NBTConstants.TYPE_BYTE); data.writeInt(1 << 18); data.close();
        NBTInputStream input = new NBTInputStream(new ByteArrayInputStream(bytes.toByteArray()), false);
        try {
            input.readTag();
            fail("Слишком большой список должен отклоняться до чтения содержимого");
        } catch(IOException expected) {
            assertTrue(expected.getMessage().contains("Too many NBT list elements"));
        } finally { input.close(); }
        bytes = new ByteArrayOutputStream();
        data = new java.io.DataOutputStream(bytes);
        data.writeByte(NBTConstants.TYPE_LONG_ARRAY); data.writeShort(0);
        data.writeInt(1 << 24); data.close();
        input = new NBTInputStream(new ByteArrayInputStream(bytes.toByteArray()), false);
        try {
            input.readTag();
            fail("Слишком большой массив должен отклоняться до выделения памяти");
        } catch(IOException expected) {
            assertTrue(expected.getMessage().contains("NBT allocation budget exceeded"));
        } finally { input.close(); }
    }

    private static String resourceText(String name) throws Exception {
        InputStream input = PortingSelfTest.class.getResourceAsStream("/resources/" + name);
        if (input == null)
            throw new AssertionError("Нет ресурса " + name);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            byte[] buffer = new byte[4096];
            int length;
            while ((length = input.read(buffer)) != -1)
                output.write(buffer, 0, length);
        } finally {
            input.close();
        }
        return new String(output.toByteArray(), Charset.forName("UTF-8"));
    }

    private static List<String> templateKeys(String text) {
        List<String> result = new ArrayList<String>();
        for (String line : text.split("\\r\\n|\\n|\\r", -1)) {
            if (line.trim().startsWith("#") || line.trim().isEmpty())
                continue;
            int colon = line.indexOf(':');
            if (colon >= 0)
                result.add(line.substring(0, colon).trim());
        }
        return result;
    }

    private static List<String> tokens(String text, String regex) {
        StringBuilder values = new StringBuilder();
        for (String line : text.split("\\r\\n|\\n|\\r", -1)) {
            if (line.trim().startsWith("#") || line.trim().isEmpty())
                continue;
            values.append(line).append('\n');
        }
        Set<String> unique = new TreeSet<String>();
        Matcher matcher = Pattern.compile(regex).matcher(values.toString());
        while (matcher.find())
            unique.add(matcher.group());
        return new ArrayList<String>(unique);
    }

    private static List<String> valuesOnly(String text) {
        List<String> result = new ArrayList<String>();
        for (String line : text.split("\\r\\n|\\n|\\r", -1)) {
            if (line.trim().startsWith("#") || line.trim().isEmpty())
                continue;
            int comment = line.indexOf(" # ");
            if (comment >= 0)
                line = line.substring(0, comment);
            result.add(line.trim());
        }
        return result;
    }

    private static final class TestHandler extends Handler {
        TestHandler() { super(null); }

        @Override
        public boolean perform(CommandSender sender,
                                LinkedHashMap<String, Parser.Argument> arguments) {
            return false;
        }

        static double amount(Parser.Argument argument) throws InvalidUsage {
            return positiveAmount(argument, false);
        }
    }

    private static void cleanup(File directory) {
        File[] files = directory.listFiles();
        if (files != null)
            for (File file : files)
                file.delete();
        directory.delete();
    }
}
