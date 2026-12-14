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
 */
public final class Constants {
    private Constants() { }

    /** В iConomy 6 {@code Nodes.Major} — объект с методом getStringList(). */
    public static final class Nodes {
        private final com.iCo.Constants.Nodes delegate;

        private Nodes(com.iCo.Constants.Nodes delegate) {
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

    public static final Nodes Major = new Nodes(com.iCo.Constants.Nodes.Major);
    public static final Nodes Minor = new Nodes(com.iCo.Constants.Nodes.Minor);
}
