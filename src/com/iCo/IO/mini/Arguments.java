package com.iCo.IO.mini;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

public class Arguments {
    private String key;
    private LinkedHashMap<String, String> values;
    private boolean caseSensitive;

    /**
     * Create a new value-mapped database entry.
     *
     * @param key Current line Entry Key
     */
    public Arguments(Object key) {
        this.caseSensitive = false;
        // Ключ строки файла хранится в той же кодировке, что и значения:
        // иначе имя с пробелом при перезагрузке превращалось в первое слово.
        this.key = Dict.encodeSpaces(parseKey(key));
        this.values = new LinkedHashMap<String, String>();
    }

    public Arguments(Object key, boolean caseSensitive) {
        this.caseSensitive = caseSensitive;
        this.key = Dict.encodeSpaces(parseKey(key));
        this.values = new LinkedHashMap<String, String>();
    }

    public String getKey() {
        return Dict.decodeSpaces(this.key);
    }

    private String encode(String data) {
        return Dict.encodeSpaces(data);
    }

    private String decode(String data) {
        // Отсутствующий ключ раньше давал NullPointerException внутри decode().
        return Dict.decodeSpaces(data);
    }

    public boolean hasKey(Object key) {
        return this.values.containsKey(this.encode(parseKey(key)));
    }

    public void setValue(String key, Object value) {
        if(key == null)
            return;
        this.values.put(this.encode(parseKey(key)), this.encode(String.valueOf(value)));
    }

    public String getValue(String key) {
        // setValue() кодирует пробелы в ключе; поиск по сырому ключу всегда
        // давал null для таких записей.
        return this.decode(this.values.get(this.encode(parseKey(key))));
    }

    /** Числовые геттеры сообщают об отсутствии ключа предсказуемым исключением. */
    private String required(String key) throws NumberFormatException {
        String value = this.getValue(key);
        if(value == null || value.isEmpty())
            throw new NumberFormatException("Отсутствует значение " + key);
        return value;
    }

    public Integer getInteger(String key) throws NumberFormatException {
        return Integer.valueOf(this.required(key));
    }

    public Double getDouble(String key) throws NumberFormatException {
        return Double.valueOf(this.required(key));
    }

    public Long getLong(String key) throws NumberFormatException {
        return Long.valueOf(this.required(key));
    }

    public Float getFloat(String key) throws NumberFormatException {
        return Float.valueOf(this.required(key));
    }

    public Short getShort(String key) throws NumberFormatException {
        return Short.valueOf(this.required(key));
    }

    public Boolean getBoolean(String key) {
        return Boolean.valueOf(this.getValue(key));
    }

    public String[] getArray(String key) {
        String value = this.getValue(key);

        if(value == null)
            return null;
        // Массив из одного элемента пишется без запятой, но должен читаться
        // как массив, а не как отсутствующее значение.
        if(!value.contains(Dict.ARRAY_SPLIT))
            return new String[] { value.trim() };
        // split без limit отбрасывал пустой последний элемент ("a,b," -> 2).
        return this.trim(value.split(Dict.ARRAY_SPLIT, -1));
    }

    private String[] trim(String[] values) {
        for (int i = 0, length = values.length; i < length; i++)
            if (values[i] != null)
                values[i] = values[i].trim();

        return values;
    }

    private String parseKey(Object key) {
        if(key == null)
            return "";
        if(this.caseSensitive)
            return String.valueOf(key);

        return String.valueOf(key).toLowerCase(Locale.US);
    }

    private List trim(List values) {
        List trimmed = new ArrayList();

        for (int i = 0, length = values.size(); i < length; i++) {
            String v = (String) values.get(i);

            if (v != null) v = v.trim();

            trimmed.add(v);
        }

        return trimmed;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(this.key).append(Dict.SPACER);

        for(String k: this.values.keySet())
            sb.append(k).append(Dict.ARGUMENT_SPLIT).append(this.values.get(k)).append(Dict.SPACER);

        return sb.toString().trim();
    }

    public Arguments copy() {
        return this.withKey(this.key);
    }

    /** Копия записи с другим ключом: строка файла должна содержать НОВОЕ имя. */
    public Arguments withKey(Object key) {
        Arguments copy = new Arguments(key, this.caseSensitive);

        for(String k: this.values.keySet())
            copy.values.put(k, this.values.get(k));

        return copy;
    }
}