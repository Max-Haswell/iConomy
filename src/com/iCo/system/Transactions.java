package com.iCo.system;

import com.iCo.Constants;
import com.iCo.IO.mini.Arguments;
import com.iCo.IO.mini.Mini;
import com.iCo.iConomy;
import com.iCo.util.Common;
import org.apache.commons.dbutils.DbUtils;
import org.apache.commons.dbutils.QueryRunner;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

public class Transactions {
    /**
     * Insert a balance transaction change or update.
     *
     * @param data Transaction class
     */
    public static void insert(Transaction data) {
        if (!Constants.Nodes.Logging.getBoolean() || data == null)
            return;
        if (iConomy.Database == null)
            return;

        if (!iConomy.Database.isSQL()) {
            try {
                Mini database = iConomy.Database.getTransactionDatabase();

                if (database == null)
                    return;

                // Раньше индексом были секунды: несколько операций за одну
                // секунду перезаписывали друг друга в transactions.mini.
                Arguments entry = new Arguments(UUID.randomUUID().toString());
                entry.setValue("time", data.time);
                entry.setValue("where", data.where);
                entry.setValue("from", data.from);
                entry.setValue("to", data.to);
                entry.setValue("from_balance", data.fromBalance);
                entry.setValue("to_balance", data.toBalance);
                entry.setValue("gain", data.gain);
                entry.setValue("loss", data.loss);
                entry.setValue("set", data.set);
                database.addIndex(entry);
                database.update();
            } catch (RuntimeException ex) {
                // Mini.update() бросает IllegalStateException при сбое записи;
                // журнал не должен откатывать уже проведённую операцию.
                Common.warn("[iCo] Не удалось сохранить журнал транзакций: " + ex);
            }
            return;
        }

        try {
            insertSql(data);
        } catch (RuntimeException ex) {
            Common.warn("[iCo] Не удалось сохранить журнал транзакций: " + ex);
        }
    }

    /**
     * Имя таблицы журнала согласовано с основной таблицей счетов: оба имени
     * проходят один whitelist. Раньше журнал брал сырое значение из конфига.
     */
    public static String transactionTable() {
        return Queried.safeTableName(
                Constants.Nodes.DatabaseTable.toString(), false) + "_transactions";
    }

    /** Запись транзакции в SQL-бэкенд (раньше логирование молча пропадало). */
    private static void insertSql(Transaction data) {
        String table = transactionTable();
        String sql = "INSERT INTO " + table
                + " (id, event_time, where_name, from_name, to_name,"
                + " from_balance, to_balance, gain, loss, set_balance)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        Connection c = null;
        try {
            c = iConomy.Database.getConnection();
            QueryRunner run = new QueryRunner();
            run.update(c, sql,
                    UUID.randomUUID().toString(),
                    data.time,
                    data.where,
                    data.from,
                    data.to,
                    data.fromBalance,
                    data.toBalance,
                    data.gain,
                    data.loss,
                    data.set);
        } catch (SQLException ex) {
            Common.warn("[iCo] Не удалось записать транзакцию: " + ex);
        } finally {
            if (c != null) {
                try {
                    DbUtils.close(c);
                } catch (SQLException ex) {
                    Common.warn("[iCo] Не удалось закрыть соединение: " + ex);
                }
            }
        }
    }
}
