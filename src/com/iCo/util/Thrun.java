package com.iCo.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Фоновая задача iConomy.
 *
 * <p>Исторически это был обычный non-daemon {@link Thread}: при остановке
 * HaswellCore такой поток мог продолжать работу после {@code onDisable()} и
 * обращаться к уже обнулённым статическим полям, а JVM не завершалась, пока
 * поток не закончит. Теперь потоки демонические, отслеживаются и явно
 * останавливаются при выключении плагина.</p>
 *
 * <p>Задачи, которые обращаются к Bukkit API (инвентари, опыт, список
 * онлайн-игроков), сюда передавать нельзя — они выполняются в главном потоке
 * сервера (см. {@code iConomy.onEnable()}).</p>
 */
public class Thrun extends Thread {
    private static final List<Thrun> ACTIVE = Collections.synchronizedList(new ArrayList<Thrun>());
    private static volatile int sequence = 0;

    private final Runnable r;

    public Thrun(Runnable r) {
        this.r = r;
        setDaemon(true);
        setName("iConomy-worker-" + (++sequence));
    }

    @Override
    public void run() {
        try {
            r.run();
        } finally {
            ACTIVE.remove(this);
        }
    }

    public static Thrun init(Runnable r) {
        Thrun tr = new Thrun(r);
        ACTIVE.add(tr);
        tr.start();
        return tr;
    }

    /**
     * Вызывается из {@code onDisable()} до обнуления статических полей плагина:
     * даёт фоновым задачам шанс завершиться и не даёт им писать в мёртвую БД.
     */
    public static void shutdown() {
        List<Thrun> pending;
        synchronized (ACTIVE) {
            pending = new ArrayList<Thrun>(ACTIVE);
            ACTIVE.clear();
        }

        for (Thrun thread : pending) {
            if (!thread.isAlive())
                continue;

            thread.interrupt();
            try {
                thread.join(1000L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }
}
