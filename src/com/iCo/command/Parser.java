package com.iCo.command;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;

public class Parser {
    // Linking those hashies.
    private LinkedHashMap<String, String[]> commands;
    private LinkedHashMap<String, Handler> handlers;
    private LinkedHashMap<String, Object> arguments;
    private LinkedHashMap<String, String[]> help;
    private LinkedHashMap<String, String> permissions;

    // General String data.
    private String message;
    private String[] message_split;
    private ArrayList<String> command_list;

    // Key Map
    private final String BASE = "/";
    private final String ENDVARIABLE = "~";
    private final String VARIABLE = "+";
    private final String COMMAND = "-";
    private final String FCSPLIT = "|";
    private final String CSPLIT = "\\|";
    private final String SPLIT = " ";

    // Mapping
    private Object[] mapping;

    // Found which
    public String found;
    /** Был ли вообще сопоставлен шаблон команды (включая fallback /money +name). */
    private boolean matched = false;

    public Parser() {
        this.commands = new LinkedHashMap<String, String[]>();
        this.handlers = new LinkedHashMap<String, Handler>();
        this.arguments = new LinkedHashMap<String, Object>();
        this.help = new LinkedHashMap<String, String[]>();
        this.permissions = new LinkedHashMap<String, String>();
        this.command_list = new ArrayList<String>();
        this.mapping = new Object[]{};
        this.found = "";
        this.matched = false;
    }

    public String[] getCommands() {
        return command_list.toArray(new String[]{});
    }

    /** false означает: ни один зарегистрированный шаблон команды не подошёл. */
    public boolean hasMatch() {
        return matched;
    }

    public void add(String Command, Handler Handler) {
        // Сторонний код может зарегистрировать шаблон без ведущего '/' или с
        // null: substring(1) тогда ронял включение плагина.
        if(Command == null || Command.trim().isEmpty())
            return;
        String[] sections = Command.trim().split(SPLIT);
        String base = sections[0];
        String name = (base.startsWith("/") ? base.substring(1) : base)
                .toLowerCase(Locale.US);
        this.commands.put(Command, sections);

        if(!this.handlers.containsKey(name))
            this.handlers.put(name, Handler);

        this.handlers.put(Command, Handler);
        // getCommands() раньше возвращал "money" 12 раз — по числу команд.
        if(!this.command_list.contains(name))
            this.command_list.add(name);
    }

    public void setHelp(String command, String[] help) {
        this.help.put(command, help);
    }

    public boolean hasHelp(String command) {
        return this.help.containsKey(command);
    }

    public LinkedHashMap<String, String[]> getHelp() {
        return this.help;
    }

    public String[] getHelp(String command) {
        return this.help.get(command);
    }

    public void setPermission(String Command, String level) {
        this.permissions.put(Command, level);
    }

    public Handler getHandler() {
        if(this.found == null || this.found.isEmpty()) return null;

        return this.handlers.get(this.found);
    }

    public Handler getHandler(String Command) {
        return Command == null ? null
                : this.handlers.get(Command.toLowerCase(Locale.US));
    }

    public boolean hasPermission(String Command) {
        return this.permissions.containsKey(Command);
    }

    public String getPermission(String Command) {
        return this.permissions.get(Command);
    }

    public void save(String message) {
        this.arguments = new LinkedHashMap<String, Object>();
        this.mapping = new Object[]{};
        this.found = "";
        this.matched = false;

        this.message = message == null ? "" : message.trim();
        this.message_split = this.message.isEmpty()
                ? new String[0] : this.message.split("\\s+");
    }

    /** Ключ аргумента: `amount:empty` -> `amount`, `amount:` -> `amount`. */
    private static String variableKey(String variable) {
        int colon = variable.indexOf(':');
        return colon >= 0 ? variable.substring(0, colon) : variable;
    }

    /** Значение по умолчанию: `amount:empty` -> `empty`, без значения -> `0`. */
    private static Object variableDefault(String variable) {
        int colon = variable.indexOf(':');
        return (colon >= 0 && colon + 1 < variable.length())
                ? variable.substring(colon + 1) : "0";
    }

    public String base() {
        if (message_split == null || message_split.length == 0) return null;
        for (String command : commands.keySet()) {
            String[] command_split = commands.get(command);
            int location = 0;

            if (command_split.length == 0) continue;
            for (String section : command_split) {
                if (section.isEmpty()) continue;
                String symbol = section.substring(0, 1);
                String variable = section.substring(1, section.length());
                boolean split = variable.contains(FCSPLIT);

                if (section.startsWith(BASE)) {
                    if (split) {
                        for (String against : variable.split(CSPLIT))
                            if ((symbol + against).equalsIgnoreCase(message_split[location])) return against;

                        break;
                    } else {
                        if (section.equalsIgnoreCase(message_split[location])) return variable;
                        break;
                    }
                }
            }
        }

        return null;
    }

    public String command() {
        if (message_split == null || message_split.length == 0) return null;
        for (String command : commands.keySet()) {
            String[] command_split = commands.get(command);
            int location = 0;

            if (command_split.length == 0) continue;
            for (String section : command_split) {
                if (section.isEmpty()) continue;
                String symbol = section.substring(0, 1);
                String variable = section.substring(1, section.length());
                boolean split = variable.contains(FCSPLIT);

                if (symbol.equals(COMMAND)) {
                    if (message_split.length <= location) break;
                    if (split) {
                        for (String against : variable.split(CSPLIT))
                            if (against.equalsIgnoreCase(message_split[location]) || (symbol + against).equalsIgnoreCase(message_split[location]))
                                return against;

                        break;
                    } else {
                        if (variable.equalsIgnoreCase(message_split[location]) || section.equalsIgnoreCase(message_split[location]))
                            return variable;

                        break;
                    }
                }

                location++;
            }
        }

        return null;
    }

    public ArrayList<Object> parse() {
        this.found = "";
        this.matched = false;
        this.arguments = new LinkedHashMap<String, Object>();

        if (message_split == null || message_split.length == 0) {
            return new ArrayList<Object>();
        }

        // Аргументы каждой команды собираются отдельно: раньше неудачные
        // шаблоны оставляли свои +name/+amount в общей карте, и /money top
        // получал в аргументах строку "-t" вместо ника.
        LinkedHashMap<String, Object> fallback = null;

        for (String command : commands.keySet()) {
            String[] command_split = commands.get(command);
            LinkedHashMap<String, Object> candidate = new LinkedHashMap<String, Object>();
            boolean matched = true;
            boolean foundCommand = false;
            boolean consumesRest = false;
            int location = 0;

            if (command_split.length == 0) continue;
            for (String section : command_split) {
                if (section.isEmpty()) continue;
                String symbol = section.substring(0, 1);
                String variable = section.substring(1, section.length());
                boolean split = variable.contains(FCSPLIT);
                boolean found = false;

                if (section.startsWith(BASE) || section.startsWith(COMMAND)) {
                    if (message_split.length <= location) {
                        matched = false;
                        break;
                    }

                    if (split) {
                        for (String against : variable.split(CSPLIT)) {
                            if ((section.startsWith(COMMAND) ? against : symbol + against).equalsIgnoreCase(message_split[location])
                                    || (section.startsWith(COMMAND) ? symbol + against : symbol + against).equalsIgnoreCase(message_split[location])) {
                                found = true;

                                if(section.startsWith(COMMAND))
                                    foundCommand = true;
                                break;
                            }
                        }
                    } else {
                        if ((section.startsWith(COMMAND) ? variable : section).equalsIgnoreCase(message_split[location])
                                || (section.startsWith(COMMAND) ? section : section).equalsIgnoreCase(message_split[location])) {
                            found = true;

                            if(section.startsWith(COMMAND))
                                foundCommand = true;
                        }
                    }

                    if(!found) {
                        matched = false;
                        break;
                    }
                }

                if (section.startsWith(VARIABLE)) {
                    String key = variableKey(variable);
                    if (message_split.length <= location)
                        candidate.put(key, variableDefault(variable));
                    else
                        candidate.put(key, message_split[location]);
                }

                if (section.startsWith(ENDVARIABLE)) {
                    consumesRest = true;
                    String key = variableKey(variable);
                    if (message_split.length <= location)
                        candidate.put(key, variableDefault(variable));
                    else
                        candidate.put(key, combine(location, message_split, " "));
                }

                ++location;
            }

            // Аргументов больше, чем секций шаблона: "/money top junk"
            // раньше молча считалось успешной командой.
            if(matched && !consumesRest && message_split.length > location)
                matched = false;
            if(!matched)
                continue;
            this.matched = true;
            if(foundCommand) {
                this.found = command;
                this.arguments = candidate;
                return new ArrayList<Object>(candidate.values());
            }
            // Шаблон без подкоманды (/money +name) используется обработчиком
            // по умолчанию, но не должен затирать аргументы найденной команды.
            if(fallback == null)
                fallback = candidate;
        }

        if(fallback != null)
            this.arguments = fallback;
        return new ArrayList<Object>(this.arguments.values());
    }

    public LinkedHashMap<String, Argument> getArguments() {
        if(this.arguments == null) return null;

        LinkedHashMap<String, Argument> Arguments = new LinkedHashMap<String, Argument>();
        for(String key: this.arguments.keySet())
            Arguments.put(key, new Argument(key, this.arguments.get(key)));

        return Arguments;
    }

    public Object getValue(String argument) {
        if(this.arguments == null) return null;
        return (this.arguments.containsKey(argument)) ? this.arguments.get(argument) : null;
    }

    public String getString(String argument) {
        if(this.arguments == null) return null;
        return (this.arguments.containsKey(argument)) ? String.valueOf(this.arguments.get(argument)) : null;
    }

    public int getInteger(String argument) {
        if (this.arguments == null) return 0;
        int value = 0;

        try {
            value = (this.arguments.containsKey(argument)) ? Integer.valueOf(String.valueOf(this.arguments.get(argument))) : 0;
        } catch (NumberFormatException ex) { }

        return value;
    }

    public boolean getBoolean(String argument) {
        if (this.arguments == null) return false;
        return (this.arguments.containsKey(argument)) ? Boolean.parseBoolean(String.valueOf(this.arguments.get(argument))) : false;
    }

    public class InvalidSyntaxException extends Exception {
        public InvalidSyntaxException(String message) {
            super(message);
        }
    }

    private String combine(int startIndex, String[] string, String seperator) {
        StringBuilder builder = new StringBuilder();

        for (int i = startIndex; i < string.length; i++) {
            builder.append(string[i]);
            builder.append(seperator);
        }

        if(builder.length() == 0)
            return "";

        builder.delete(builder.length() - seperator.length(), builder.length());
        return builder.toString();
    }

    public class Argument {
        private String name;
        private Object value;

        public Argument(String name, Object value) {
            this.name = name;
            this.value = value;
        }

        public String getName() {
            return name;
        }

        public Object getValue() {
            return value;
        }

        public String getStringValue() {
            return value == null ? "" : String.valueOf(value);
        }

        public Boolean getBooleanValue() {
            return Boolean.parseBoolean(String.valueOf(value));
        }

        public Double getDoubleValue() throws NumberFormatException {
            return Double.valueOf(String.valueOf(this.value));
        }

        public Integer getIntegerValue() throws NumberFormatException {
            return Integer.valueOf(String.valueOf(this.value));
        }
    }
}
