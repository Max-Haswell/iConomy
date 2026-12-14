package com.iCo6;

import java.util.ArrayList;
import java.util.List;

/**
 * Слой совместимости с LWC 4.6.36.
 *
 * <p>LWC скомпилирован против iConomy 6 и обращается к {@code com.iCo6.*}.
 * На HaswellCore main-класс iConomy — {@code com.iCo.iConomy}, поэтому LWC
 * выбирает адаптер {@code iConomy6Currency} и без этих классов молча
 * остаётся с {@code NoCurrency}. Обёртки не хранят состояние и читают
 * актуальные значения из {@code com.iCo.Constants.Nodes}.
 *
 * <p>В iConomy 6 {@code Constants.Nodes} был перечислением, поэтому адаптер LWC
 * пишет {@code Constants.Nodes.Major.getStringList()}. Здесь сохранена ровно
 * та же цепочка имён: {@code Nodes.Major} — статическое поле вложенного класса.
 */
public final class Constants {
    private Constants() { }

    public static final class Nodes {
        private Nodes() { }

        public static final Entry Major = new Entry(com.iCo.Constants.Nodes.Major);
        public static final Entry Minor = new Entry(com.iCo.Constants.Nodes.Minor);

        /** Аналог одной константы перечисления Nodes из iConomy 6. */
        public static final class Entry {
            private final com.iCo.Constants.Nodes delegate;

            private Entry(com.iCo.Constants.Nodes delegate) {
                this.delegate = delegate;
            }

            public List<String> getStringList() {
                List<String> result = new ArrayList<String>();
                for(String item : delegate.getStringList())
                    result.add(item);
                return result;
            }

            @Override
            public String toString() {
                return delegate.toString();
            }
        }
    }
}
