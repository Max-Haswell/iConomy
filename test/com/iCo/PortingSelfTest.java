package com.iCo;

import com.iCo.IO.mini.Arguments;
import com.iCo.IO.mini.file.Manager;
import com.iCo.util.nbt.CompoundTag;
import com.iCo.util.nbt.NBTInputStream;
import com.iCo.util.nbt.NBTOutputStream;
import com.iCo.util.nbt.StringTag;
import com.iCo.util.nbt.Tag;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * JUnit-проверки портирования v7.15. Не требуют Bukkit-сервера: тестируются
 * только чистые Java-компоненты (MiNiDB, NBT, слой совместимости LWC).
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
            for(File file : directory.listFiles())
                file.delete();
            directory.delete();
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
    public void uuidMigrationScriptIsSafe() throws Exception {
        String sql = new String(Files.readAllBytes(
                new File("src/resources/SQL/Core/Migrate-Add-UUID.sql").toPath()),
                Charset.forName("UTF-8"));
        assertTrue(sql.contains("ADD COLUMN uuid"));
        assertFalse(sql.contains("DROP TABLE"));
    }

    @Test
    public void accountStorageContractExists() {
        assertTrue(new com.iCo.system.QueriedStorage()
                instanceof com.iCo.system.AccountStorage);
    }


}
