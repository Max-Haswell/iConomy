package com.iCo.util;

import com.iCo.iConomy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.bukkit.scheduler.BukkitTask;

/**
 * Асинхронная SQL-задача iConomy.
 *
 * <p>Исторически это был обычный non-daemon {@link Thread}: при остановке
 * HaswellCore такой поток мог продолжать работу после {@code onDisable()} и
 * обращаться к уже закрытому пулу соединений. Сначала потоки стали демонами,
 * а в v7.15 задачи передаются в {@code BukkitScheduler.runTaskAsynchronously}:
 * ядро само останавливает их при выключении плагина, а задачи можно отменить
 * через {@link #shutdown()}. Если Bukkit ещё недоступен (тесты, утилиты
 * импорта), остаётся фолбэк на daemon-поток.</p>
 *
 * <p>Задачи, которые обращаются к Bukkit API (инвентари, опыт, список
 * онлайн-игроков), сюда передавать нельзя — они выполняются в главном потоке
 * сервера (см. {@code iConomy.onEnable()}).</p>
 */
public final class Thrun {
    private static final List<BukkitTask> TASKS = Collections.synchronizedList(new ArrayList<BukkitTask>());
    private static final List<Thread> FALLBACK = Collections.synchronizedList(new ArrayList<Thread>());
    private static volatile int sequence = 0;

    private Thrun() { }

    public static void init(Runnable r) {
        schedule(r);
    }

    private static void schedule(final Runnable r) {
        iConomy plugin = iConomy.getPlugin();
        if(plugin != null && plugin.isEnabled()) {
            try {
                BukkitTask task = plugin.getServer().getScheduler().runTaskAsynchronously(
                        plugin, new Runnable() {
                            public void run() {
                                try {
                                    r.run();
                                } catch (RuntimeException ex) {
                                    Common.warn("[iCo] Ошибка асинхронной SQL-задачи: " + ex);
                                }
                            }
                        });
                TASKS.add(task);
                prune(plugin);
                return;
            } catch (RuntimeException ex) {
                Common.warn("[iCo] Планировщик Bukkit недоступен, используется daemon-поток: " + ex);
            }
        }

        Thread thread = new Thread(r, "iConomy-worker-" + (++sequence));
        thread.setDaemon(true);
        FALLBACK.add(thread);
        thread.start();
        prune(null);
    }

    private static void prune(iConomy plugin) {
        // Список BukkitTask раньше только рос: завершённые задачи висели в
        // памяти до выключения сервера, потому что чистился лишь FALLBACK.
        if(plugin != null && plugin.isEnabled()) {
            synchronized (TASKS) {
                for(int i = TASKS.size() - 1; i >= 0; i--) {
                    try {
                        int id = TASKS.get(i).getTaskId();
                        org.bukkit.scheduler.BukkitScheduler scheduler =
                                plugin.getServer().getScheduler();
                        if(!scheduler.isCurrentlyRunning(id) && !scheduler.isQueued(id))
                            TASKS.remove(i);
                    } catch (RuntimeException ignored) { }
                }
            }
        }

        synchronized (FALLBACK) {
            for(int i = FALLBACK.size() - 1; i >= 0; i--)
                if(!FALLBACK.get(i).isAlive())
                    FALLBACK.remove(i);
        }
    }

    /** Вызывается из {@code onDisable()} до закрытия пула соединений. */
    public static void shutdown() {
        List<BukkitTask> pending;
        synchronized (TASKS) {
            pending = new ArrayList<BukkitTask>(TASKS);
            TASKS.clear();
        }
        for(BukkitTask task : pending) {
            try {
                task.cancel();
            } catch (RuntimeException ignored) { }
        }

        List<Thread> threads;
        synchronized (FALLBACK) {
            threads = new ArrayList<Thread>(FALLBACK);
            FALLBACK.clear();
        }
        for(Thread thread : threads) {
            if(!thread.isAlive())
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
