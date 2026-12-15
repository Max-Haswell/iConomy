package com.iCo.IO.mini;

import com.iCo.util.Common;

import com.iCo.IO.mini.file.Manager;
import java.io.File;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.Locale;
import java.util.Map;

/**
    Copyright (c) 2011, Nijiko Yonskai (@nijikokun) <nijikokun@gmail.com>
    All rights reserved.

    Redistribution and use in source and binary forms, with or without
    modification, are permitted provided that the following conditions are met:

        1. Redistributions of source code must retain the above copyright
            notice, this list of conditions and the following disclaimer.

        2. Redistributions in binary form must reproduce the above copyright
            notice, this list of conditions and the following disclaimer in the
            documentation and/or other materials provided with the distribution.

        3. Neither the name of Nijiko Yonskai nor the
            names of its contributors may be used to endorse or promote products
            derived from this software without specific prior written permission.

    THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
    ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
    WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
    DISCLAIMED. IN NO EVENT SHALL Nijiko Yonskai BE LIABLE FOR ANY
    DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
    (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
    LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND
    ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
    (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
    SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

/**
 * MiNiDB (MiNimalistic Database)
 *
 * @version 0.2
 * @copyright 2011
 * @author Nijikokun (@nijikokun) <nijikokun@gmail.com>
 */
public class Mini {
    private String folder;
    private String database;
    private String source;
    private boolean changed = false;
    private boolean caseSensitive = false;
    private Manager Database;
    private LinkedHashMap<String, Arguments> Indexes;
    private LinkedHashMap<String, Arguments> pushedIndexes;

    /**
     * Initialize a new MiNiDB, creates database if it does not exist.
     *
     * @param folder Location of database file.
     * @param database Database File Name, any extension can be used.
     */
    public Mini(String folder, String database) {
        this.database = database;
        this.folder = folder;
        this.Database = new Manager(this.folder, this.database, true);
        this.read();
    }
    
    /**
     * Initialize a new Minidb, creates if it does not exist, and also states
     * whether or not the keys are case sensitive.
     * 
     * @param folder
     * @param database
     * @param caseSensitive
     */
    public Mini(String folder, String database, boolean caseSensitive) {
        this.caseSensitive = caseSensitive;
        this.database = database;
        this.folder = folder;
        this.Database = new Manager(this.folder, this.database, true);
        this.read();
    }

    /**
     * Create a new minidb using a file variable.
     * Filename is the database name, path is the folder path.
     *
     * @param data
     */
    public Mini(File data) {
        this.database = data.getName();
        String parent = data.getAbsoluteFile().getParent();
        this.folder = parent == null ? "." : parent;
        this.Database = new Manager(this.folder, this.database, true);
        this.read();
    }

    /**
     * Create a new minidb using a file variable.
     * Filename is the database name, path is the folder path.
     * Allows to let you set keys case sensitive.
     *
     * @param data
     * @param caseSensitive
     */
    public Mini(File data, boolean caseSensitive) {
        this.caseSensitive = caseSensitive;
        this.database = data.getName();
        String parent = data.getAbsoluteFile().getParent();
        this.folder = parent == null ? "." : parent;
        this.Database = new Manager(this.folder, this.database, true);
        this.read();
    }

    public static void main(String[] args) {
        Mini mini = new Mini(".", "mini");
        if(!mini.hasIndex("Nijikokun"))
            mini.addIndex(new Arguments("Nijikokun"));

        Arguments row = mini.getArguments("Nijikokun");
        double amount = row.getValue("money") == null ? 0.0 : row.getDouble("money").doubleValue();
        mini.setArgument("Nijikokun", "money", (amount + 2), true);

        Common.log(mini.getArguments("Nijikokun").getDouble("money"));
        Common.log(mini.getIndices().toString());
    }

    private String[] trim(String[] values) {
        for (int i = 0, length = values.length; i < length; i++)
            if (values[i] != null)
                values[i] = values[i].trim();

        return values;
    }

    private void read() {
        this.read(true);
    }

    private synchronized void read(boolean pushed) {
        this.Database = new Manager(this.folder, this.database, true);
        this.Database.removeDuplicates();
        // Нечитаемый файл раньше давал пустую карту индексов, и ближайшая
        // запись стирала всю экономику. Лучше отказаться от загрузки плагина.
        if(!this.Database.read())
            throw new IllegalStateException("Не удалось прочитать MiNiDB "
                    + this.database + "; файл не будет перезаписан");

        this.Indexes = new LinkedHashMap<String, Arguments>();

        if(pushed)
            this.pushedIndexes = new LinkedHashMap<String, Arguments>();

        for(String line: this.Database.getLines()) {
            if(line.trim().isEmpty())
                continue;

            String[] parsed = trim(line.trim().split(Dict.SPACER));

            if(parsed[0].contains(Dict.ARGUMENT_SPLIT) || parsed[0].isEmpty())
                continue;

            Arguments entry = new Arguments(parseIndice(parsed[0]), this.caseSensitive);
            for(String item: parsed) {
                if(!item.contains(Dict.ARGUMENT_SPLIT)) continue;
                String[] map = trim(item.split(Dict.ARGUMENT_SPLIT, 2));
                String key = map[0], value = map[1];

                if(key == null || key.isEmpty())
                    continue;

                entry.setValue(key, value);
            }

            this.Indexes.put(parseIndice(parsed[0]), entry);
        }
    }

    /**
     * Checks to see if the index given exists in the database.
     *
     * @param index (<code>String</code>) Index value or name
     * @return
     */
    public synchronized boolean hasIndex(Object index) {
        return this.Indexes.containsKey(parseIndice(index));
    }

    /**
     * Grab the complete list of indices with arguments and all.
     *
     * @return LinkedHashMap<String, Arguments>
     */
    public synchronized LinkedHashMap<String, Arguments> getIndices() {
        // Возвращаем глубокую копию: внешний код не меняет ни карту, ни
        // сами Arguments в обход setArgument()/changed.
        LinkedHashMap<String, Arguments> copy = new LinkedHashMap<String, Arguments>();
        for(Map.Entry<String, Arguments> entry : this.Indexes.entrySet())
            // Внешний API работает с обычными именами, а не с кодировкой файла.
            copy.put(Dict.decodeSpaces(entry.getKey()), entry.getValue().copy());
        return copy;
    }

    /**
     * Creates a new index value-map in the current database or updates a pre-existing index
     * with new Arguments.
     *
     * @param entry Arguments value-mapped entries with Entry index for the initializer.
     */
    public void addIndex(Arguments entry) {
        if(entry == null)
            return;
        this.addIndex(entry.getKey(), entry);
    }

    /**
     * Creates a new index value-map in the current database or updates a pre-existing index
     * with new Arguments.
     *
     * @param index Entry index in database, used to grab value-mapped data later on.
     * @param entry Arguments value-mapped entries with Entry index for the initializer.
     */
    public synchronized void addIndex(Object index, Arguments entry) {
        if(entry == null || index == null)
            return;
        String key = parseIndice(index);
        // Защитная копия с ключом самого индекса: иначе строка файла
        // содержала бы имя из Arguments, а карта — другое имя.
        Arguments copy = entry.withKey(index);
        // Индекс должен быть виден hasIndex()/getArguments()/setArgument() до
        // первой записи: иначе setArgument() сразу после addIndex() терялся.
        this.Indexes.put(key, copy);
        this.pushedIndexes.put(key, copy);
        this.changed = true;
    }

    /**
     * Change an Indices without altering the arguments or recursive copying.<br />
     * Updates the database immediately upon alter.
     *
     * @param original (<code>String</code>) Old index value.
     * @param updated (<code>String</code>) New index value.
     * @return boolean - true or false depending on the existence of the original index.
     */
    public boolean alterIndex(Object original, String updated) {
        return this.alterIndex(original, updated, true);
    }

    /**
     * Change an Indices without altering the arguments or recursive copying.<br />
     * Allows the updating of database to be halted until explicitly given.
     *
     * @param original (<code>String</code>) Old index value.
     * @param updated (<code>String</code>) New index value.
     * @param update (<code>Boolean</code>) Update database after alter or wait until update()
     * @return boolean - true or false depending on the existence of the original index.
     */
    public synchronized boolean alterIndex(Object original, String updated, boolean update) {
        if(!hasIndex(original) || hasIndex(updated)) return false;

        Arguments data = this.Indexes.get(parseIndice(original));
        this.removeIndex(original);
        // Ключ внутри Arguments тоже должен измениться: иначе в файл попадёт
        // строка со СТАРЫМ именем, хотя индекс уже новый.
        this.addIndex(updated, data.withKey(updated));

        if(update) this.update();

        return true;
    }

    /**
     * Remove an index from the database, along with it's entries.
     *
     * @param key (<code>String</code>) Index value or name.
     */
    public synchronized void removeIndex(Object key) {
        String index = parseIndice(key);
        if(this.Indexes.remove(index) == null && !this.pushedIndexes.containsKey(index))
            return;

        // Раньше удаление перечитывало файл через Manager.remove(), но
        // оставляло pushedIndexes и changed: ближайший update() возвращал
        // удалённый счёт обратно. Теперь удаление идёт в памяти, а полный
        // образ файла записывается один раз в update().
        this.pushedIndexes.remove(index);
        this.changed = true;
    }

    /**
     * Grab value-mapping from an Index.
     *
     * @param key Database line Index used when setting the value-map
     * @return Arguments
     */
    public synchronized Arguments getArguments(Object key) {
        // Возвращаем копию: внешний код не должен менять внутренний индекс
        // минуя setArgument()/changed (правки тогда теряются при записи).
        Arguments entry = this.Indexes.get(parseIndice(key));
        return entry == null ? null : entry.copy();
    }

    /**
     * Add / Set a value map to an index, without updating the database.
     *
     * @param index (<code>String</code>) Index value or name
     * @param key (<code>String</code>) Key of the value map
     * @param value (<code>String</code>) Value of the value map
     */
    public void setArgument(String index, Object key, Object value) {
        // Раньше вызывалась String-перегрузка и массивы попадали в файл как
        // "[D@1a2b3c"; общая версия ниже уже умеет reflect-массивы.
        this.setArgument(index, key, value, false);
    }

    /**
     * Add / Set a value map to an index.<br /><br />
     *
     * This method allows the passing of the save boolean which will let you
     * determine whether or not to update the database immediately after adding
     * a new value map entry to an index.
     *
     * @param index (<code>String</code>) Index value or name
     * @param key (<code>String</code>) Key of the value map
     * @param value (<code>String</code>) Value of the value map
     * @param save (<code>Boolean</code>) Update database immediately after alter
     */
    public synchronized void setArgument(Object index, Object key, String value, boolean save) {
        if(!hasIndex(index)) return;
        this.changed = true;

        Arguments original = this.Indexes.get(parseIndice(index)).copy();
        original.setValue(parseIndice(key), value);

        // Индекс должен видеть новое значение ДО update(): иначе два
        // последовательных setArgument() теряли первое изменение.
        this.Indexes.put(parseIndice(index), original);
        this.pushedIndexes.put(parseIndice(index), original);
        if(save) this.update();
    }

    public synchronized void setArgument(Object index, Object key, Object value, boolean save) {
        StringBuilder formatted = new StringBuilder();
        // Поддерживаем любую Collection, а не только java.util.ArrayList:
        // Arrays.asList(), LinkedList и singletonList писались как "[a]".
        boolean collection = (value != null && value.getClass().isArray())
                || value instanceof Collection;

        if(value != null && value.getClass().isArray()) {
            int length = java.lang.reflect.Array.getLength(value);
            for(int i = 0; i < length; i++)
                formatted.append(java.lang.reflect.Array.get(value, i)).append(',');
        } else if(value instanceof Collection) {
            for(Object v: (Collection<?>) value)
                formatted.append(v).append(',');
        }

        String text;
        if(formatted.length() > 0)
            text = formatted.substring(0, formatted.length() - 1);
        else if(collection)
            text = "";
        else
            text = String.valueOf(value);

        this.setArgument(parseIndice(index), parseIndice(key), text, save);
    }

    /**
     * Update pushes the new indices into the file, while removing the old index attributes
     */
    public synchronized void update() {
        if(!this.changed)
            return;

        // Раньше каждая правка удаляла строку, перечитывала файл и дописывала
        // новую: N изменений давали N полных перезаписей, а FileWriter мог
        // оставить обрезанный файл. Теперь формируем полный образ в памяти
        // и один раз атомарно заменяем файл.
        LinkedHashMap<String, Arguments> merged =
                new LinkedHashMap<String, Arguments>(this.Indexes);

        for(Map.Entry<String, Arguments> entry : this.pushedIndexes.entrySet()) {
            Arguments current = merged.get(entry.getKey());
            if(current == null || !current.toString().equals(entry.getValue().toString()))
                merged.put(entry.getKey(), entry.getValue());
        }

        LinkedList<String> lines = new LinkedList<String>();
        for(Arguments entry : merged.values())
            lines.add(entry.toString());

        if(!this.Database.atomicWrite(lines)) {
            // Не сбрасываем changed и pushedIndexes: следующая попытка должна
            // повторить запись, а /money pay — увидеть ошибку и откатиться.
            this.Indexes = merged;
            Common.warn("[iCo] Не удалось сохранить MiNiDB " + this.database
                    + "; изменения остаются только в памяти.");
            throw new IllegalStateException("Не удалось сохранить MiNiDB " + this.database);
        }

        this.Indexes = merged;
        this.pushedIndexes.clear();
        this.changed = false;
    }

    private String parseIndice(Object key) {
        if(key == null)
            return "";
        String value = this.caseSensitive ? String.valueOf(key)
                : String.valueOf(key).toLowerCase(Locale.US);
        return Dict.encodeSpaces(value);
    }
}
