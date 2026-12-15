package com.iCo;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.iCo.util.Common;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;


public class Constants {
    public static enum Nodes {
        CodeName("", "Celty"),

        useHoldingsPermission("System.Permissions.Use.Holdings", false),

        Minor("System.Default.Currency.Minor", new ArrayList<String>()),
        Major("System.Default.Currency.Major", new ArrayList<String>()),

        MultiWorld("System.Default.Account.MultiWorld", false),
        Balance("System.Default.Account.Holdings", 30.0),

        AllowMinor("System.Formatting.Minor", false),
        isSplit("System.Formatting.Seperate", false),
        isSingle("System.Formatting.Single", false),

        Logging("System.Logging.Enabled", false),
        Purging("System.Purging.Enabled", false),

        Interest("System.Interest.Enabled", false),
        InterestOnline("System.Interest.Online", false),
        InterestAnnounce("System.Interest.Announce.Enabled", false),
        InterestTime("System.Interest.Interval.Seconds", 60),
        InterestPercentage("System.Interest.Amount.Percent", 0.0),
        InterestCutoff("System.Interest.Amount.Cutoff", 0.0),
        InterestMin("System.Interest.Amount.Minimum", 1.0),
        InterestMax("System.Interest.Amount.Maximum", 2.0),

        DatabaseType("System.Database.Type", "MiniDB"),
        DatabaseTable("System.Database.Table", "iCo"),
        DatabaseUrl("System.Database.URL", "mysql://localhost:3306/iCo"),
        DatabaseUsername("System.Database.Username", "root"),
        DatabasePassword("System.Database.Password", ""),
        DatabaseMajorItem("System.Database.MajorItem", "GOLD_INGOT"),
        DatabaseMinorItem("System.Database.MinorItem", "IRON_INGOT"),

        Convert("System.Database.Conversion.Enabled", false),
        ConvertFrom("System.Database.Conversion.Type", "H2DB"),
        ConvertTable("System.Database.Conversion.Table", "iCo"),
        ConvertURL("System.Database.Conversion.URL", "mysql://localhost:3306/iCo"),
        ConvertUsername("System.Database.Conversion.Username", "root"),
        ConvertPassword("System.Database.Conversion.Password", ""),
        ConvertAll("System.Database.Conversion.All", true);

        String node;
        Object value;
        /** Значение по умолчанию: /reload не должен сохранять удалённые ключи. */
        final Object defaultValue;

        private Nodes(String node, Object value) {
            this.node = node;
            this.defaultValue = copyValue(value);
            this.value = copyValue(this.defaultValue);
        }

        public String getNode() {
            return node;
        }

        public Object getValue() {
            return this.value;
        }

        public Boolean getBoolean() {
            if(value == null)
                return false;
            if(value instanceof Boolean)
                return (Boolean) value;
            return Boolean.parseBoolean(String.valueOf(value));
        }

        public Integer getInteger() {
            if(value == null)
                return 0;
            if(value instanceof Number) {
                double parsed = ((Number) value).doubleValue();
                return Common.isFinite(parsed) ? ((Number) value).intValue() : 0;
            }
            try {
                return Integer.valueOf(String.valueOf(value));
            } catch (NumberFormatException ex) {
                return 0;
            }
        }

        public Double getDouble() {
            if(value == null)
                return 0.0;
            if(value instanceof Number) {
                double parsed = ((Number) value).doubleValue();
                return Common.isFinite(parsed) ? parsed : 0.0;
            }
            try {
                double parsed = Double.parseDouble(String.valueOf(value));
                return Common.isFinite(parsed) ? parsed : 0.0;
            } catch (NumberFormatException ex) {
                return 0.0;
            }
        }

        public Long getLong() {
            if(value == null)
                return 0L;
            if(value instanceof Number) {
                double parsed = ((Number) value).doubleValue();
                return Common.isFinite(parsed) ? ((Number) value).longValue() : 0L;
            }
            try {
                return Long.valueOf(String.valueOf(value));
            } catch (NumberFormatException ex) {
                return 0L;
            }
        }

        @SuppressWarnings("unchecked")
        public List<String> getStringList() {
            if(value == null)
                return new ArrayList<String>();
            if(value instanceof List) {
                List<String> result = new ArrayList<String>();
                for(Object item: (List<Object>) value)
                    if(item != null)
                        result.add(String.valueOf(item));
                return result;
            }
            return Collections.singletonList(String.valueOf(value));
        }

        public void setValue(Object value) {
            this.value = value;
        }

        @Override
        public String toString() {
            return String.valueOf(value);
        }
    }

    private static Object copyValue(Object value) {
        return value instanceof List ? new ArrayList<Object>((List<?>) value) : value;
    }

    /** Возвращает все узлы к значениям по умолчанию (используется при /reload). */
    public static void reset() {
        for(Nodes n : Nodes.values())
            n.setValue(copyValue(n.defaultValue));
    }

    public static void load(File configuration) {
        // Enum статический: без сброса ключ, удалённый из Config.yml, продолжал
        // жить со старым значением после /reload.
        reset();
        FileConfiguration config = YamlConfiguration.loadConfiguration(configuration);

        for(Nodes n: Nodes.values())
            if(!n.getNode().isEmpty())
                if(config.get(n.getNode()) != null)
                    n.setValue(config.get(n.getNode()));

        // Ранние сборки Config.yml писали «Percentage», а код читал «Percent».
        // Поддерживаем оба ключа, чтобы интерес не обнулялся на старых конфигах.
        Object percentage = config.get("System.Interest.Amount.Percent");
        if(percentage == null)
            percentage = config.get("System.Interest.Amount.Percentage");
        if(percentage != null)
            Nodes.InterestPercentage.setValue(percentage);
    }
}
