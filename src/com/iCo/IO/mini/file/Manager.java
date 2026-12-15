package com.iCo.IO.mini.file;

import com.iCo.util.Common;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.Charset;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;

import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;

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
 * FileManager
 * An actual File Management class for reading, writing, deleting, and creating files.
 * Because, Java sucks at actually doing anything.
 *
 * @author Nijikokun (@nijikokun) <nijikokun@gmail.com>
 */
public final class Manager {

    private String directory = "";
    private String file = "";
    private String source = "";
    private LinkedList<String> lines = new LinkedList<String>();

    public Manager(String directory, String file, boolean create) {
        this.directory = directory;
        this.file = file;

        if (create)
            this.existsCreate();
    }

    public String getSource() {
        return source;
    }

    public LinkedList<String> getLines() {
        return lines;
    }

    public String getDirectory() {
        return directory;
    }

    public String getFile() {
        return file;
    }

    public void setFile(String file) {
        this.file = file;
    }

    public void setFile(String file, boolean create) {
        this.file = file;

        if (create) {
            this.create();
        }
    }

    public void setDirectory(String directory) {
        this.directory = directory;
    }

    public void setDirectory(String directory, boolean create) {
        this.directory = directory;

        if (create) {
            this.createDirectory();
        }
    }

    private void log(Level level, Object message) {
        String text = "[iCo/FileManager] " + String.valueOf(message);
        if(message instanceof Throwable)
            Common.error(text, (Throwable) message);
        else
            Common.warn(text);
    }

    /** Один и тот же ли это файл, с которым работает этот Manager. */
    private boolean isCurrentFile(String directory, String file) {
        return new File(directory, file).getAbsolutePath()
                .equals(new File(this.directory, this.file).getAbsolutePath());
    }

    /**
     * Полная перезапись файла через временный файл и атомарный rename.
     * Раньше FileWriter обрезал accounts.mini до записи: обрыв потока или
     * падение JVM в этот момент оставляло экономику с пустым/битым файлом.
     */
    public boolean atomicWrite(List<String> newLines) {
        if(newLines == null)
            return false;
        return atomicWrite(this.directory, this.file, newLines, true);
    }

    /** Полная запись указанного файла; состояние текущего файла не трогаем. */
    private boolean atomicWrite(String directory, String file,
                                List<String> newLines, boolean syncState) {
        File target = new File(directory, file);
        File temporary = null;

        try {
            new File(directory).mkdirs();
            temporary = File.createTempFile("." + file + "-", ".tmp", new File(directory));
            Files.write(temporary.toPath(), newLines, Charset.forName("UTF-8"));

            try {
                Files.move(temporary.toPath(), target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException | UnsupportedOperationException ex) {
                Files.move(temporary.toPath(), target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
            }

            if(syncState) {
                this.lines = new LinkedList<String>(newLines);
                StringBuilder sb = new StringBuilder();
                for(String line : newLines)
                    sb.append(line).append('\n');
                this.source = sb.toString().trim();
            }
            return true;
        } catch (IOException ex) {
            this.log(Level.SEVERE, ex);
            return false;
        } finally {
            if(temporary != null && temporary.exists() && !temporary.delete())
                this.log(Level.WARNING, "Не удалось удалить временный файл " + temporary);
        }
    }

    public boolean exists() {
        return this.exists(this.directory, this.file);
    }

    public boolean exists(String file) {
        return this.exists(this.directory, file);
    }

    public boolean exists(String directory, String file) {
        return (new File(directory, file)).exists();
    }

    public void existsCreate() {
        this.existsCreate(this.directory, this.file);
    }

    public void existsCreate(String directory, String file) {
        if (!((new File(directory).exists()))) {
            if (!((new File(directory, file)).exists())) {
                this.create(directory, file);
            } else {
                this.createDirectory(directory);
            }
        } else {
            if (!((new File(directory, file)).exists())) {
                this.create(directory, file);
            }
        }
    }

    public boolean delete() {
        return new File(directory, file).delete();
    }

    public boolean create() {
        return this.create(this.directory, this.file);
    }

    public boolean create(String directory, String file) {
        try {
            (new File(directory)).mkdirs();
            (new File(directory, file)).createNewFile();
        } catch (IOException ex) {
            this.log(Level.SEVERE, ex);
            return false;
        }

        return true;
    }

    public boolean createDirectory() {
        return this.createDirectory(this.directory);
    }

    public boolean createDirectory(String directory) {
        return (new File(directory)).mkdirs();
    }

    public boolean append(String data) {
        return this.append(this.directory, this.file, new String[]{ data });
    }

    public boolean append(String[] lines) {
        return this.append(this.directory, this.file, lines);
    }

    public boolean append(String file, String data) {
        return this.append(this.directory, file, new String[]{ data });
    }

    public boolean append(String file, String[] lines) {
        return this.append(this.directory, file, lines);
    }

    public boolean append(String directory, String file, String data) {
        return this.append(directory, file, new String[]{data});
    }

    public boolean append(String directory, String file, String[] lines) {
        BufferedWriter output;
        String line;

        this.existsCreate(directory, file);

        try {
            // atomicWrite() пишет UTF-8; FileWriter использовал системную
            // кодировку и портил кириллицу при дозаписи.
            output = new BufferedWriter(new OutputStreamWriter(
                    new FileOutputStream(new File(directory, file), true),
                    Charset.forName("UTF-8")));

            try {
                for (String append : lines) {
                    output.write(append);
                    output.newLine();
                }
            } catch (IOException ex) {
                this.log(Level.SEVERE, ex);
                output.close();
                return false;
            }

            output.close();

            // append() раньше оставлял getLines()/getSource() от старого файла.
            if(isCurrentFile(directory, file)) {
                for(String appended : lines)
                    this.lines.add(appended);
                StringBuilder sb = new StringBuilder();
                for(String current : this.lines)
                    sb.append(current).append('\n');
                this.source = sb.toString().trim();
            }
            return true;
        } catch (FileNotFoundException ex) {
            this.log(Level.SEVERE, ex);
        } catch (IOException ex) {
            this.log(Level.SEVERE, ex);
        }

        return false;
    }

    public boolean read() {
        return this.read(this.directory, this.file);
    }

    public boolean read(String file) {
        return this.read(this.directory, file);
    }

    public boolean read(String directory, String file) {
        List<String> read;
        try {
            read = readLines(directory, file);
        } catch (IOException ex) {
            this.log(Level.SEVERE, ex);
            return false;
        }

        // Чтение чужого файла не должно подменять lines/source текущего.
        if(!isCurrentFile(directory, file))
            return true;

        this.lines = new LinkedList<String>(read);
        StringBuilder sb = new StringBuilder();
        for(String line : read)
            sb.append(line).append('\n');
        this.source = sb.toString().trim();
        return true;
    }

    /**
     * Чтение без изменения состояния этого Manager: Files.readAllLines()
     * бросает MalformedInputException на любом повреждённом байте, а новый
     * String заменяет его, сохраняя остальные счета. Всегда UTF-8.
     */
    private List<String> readLines(String directory, String file) throws IOException {
        String text = new String(Files.readAllBytes(
                new File(directory, file).toPath()), Charset.forName("UTF-8"));
        String[] read = text.split("\\r\\n|\\n|\\r", -1);
        int limit = read.length;
        if(limit > 0 && read[limit - 1].isEmpty())
            limit--;
        List<String> result = new ArrayList<String>();
        for(int i = 0; i < limit; i++)
            result.add(read[i]);
        return result;
    }

    public boolean write(Object data) {
        return this.write(this.directory, this.file, new Object[]{data});
    }

    public boolean write(Object[] lines) {
        return this.write(this.directory, this.file, lines);
    }

    public boolean write(String file, Object data) {
        return this.write(this.directory, file, new Object[]{data});
    }

    public boolean write(String file, String[] lines) {
        return this.write(this.directory, file, lines);
    }

    public boolean write(String directory, String file, Object data) {
        return this.write(directory, file, new Object[]{data});
    }

    public boolean write(String directory, String file, Object[] lines) {
        this.existsCreate(directory, file);
        List<String> output = new ArrayList<String>();
        for(Object line : lines)
            output.add(String.valueOf(line));
        return atomicWrite(directory, file, output, isCurrentFile(directory, file));
    }

    public boolean remove(Object line) {
        return this.remove(this.directory, this.file, new Object[] { line });
    }

    public boolean remove(Object[] lines) {
        return this.remove(this.directory, this.file, lines);
    }

    public boolean remove(String file, Object[] lines) {
        return this.remove(this.directory, file, lines);
    }

    public boolean remove(String directory, String file, Object line) {
        return this.remove(directory, file, new Object[]{ line });
    }

    public boolean remove(String directory, String file, Object[] lines) {
        this.existsCreate(directory, file);
        List<String> current;
        try {
            current = readLines(directory, file);
        } catch (IOException ex) {
            this.log(Level.SEVERE, ex);
            return false;
        }

        List<String> kept = new ArrayList<String>();
        for(String line : current) {
            boolean found = false;
            for(Object candidate : lines)
                if(line.equals(String.valueOf(candidate)))
                    found = true;
            if(!found)
                kept.add(line);
        }

        return atomicWrite(directory, file, kept, isCurrentFile(directory, file));
    }

    public void removeDuplicates() {
        removeDupilcates(directory, file);
    }

    public void removeDuplicates(String file) {
        removeDupilcates(directory, file);
    }

    public void removeDupilcates(String directory, String file) {
        Set<String> uniqueLines = new LinkedHashSet<String>();
        this.existsCreate(directory, file);
        boolean readOk = false;
        boolean changed = false;

        try {
            for(String line : readLines(directory, file))
                if(!uniqueLines.add(line))
                    changed = true;
            readOk = true;
        } catch (IOException ex) {
            this.log(Level.SEVERE, ex);
        }

        // Раньше при ошибке чтения uniqueLines оставался пустым и файл счетов
        // перезаписывался пустым; кроме того, файл переписывался при каждом
        // запуске даже когда дублей не было.
        if(!readOk || !changed)
            return;

        atomicWrite(directory, file, new ArrayList<String>(uniqueLines), isCurrentFile(directory, file));
    }
}
