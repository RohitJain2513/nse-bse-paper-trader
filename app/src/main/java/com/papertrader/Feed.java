package com.papertrader;

import java.util.List;

/** A read-only source of live prices. */
interface Feed {
    /** Sign in if needed and find the instruments for these symbols. */
    void load(List<String> symbols) throws Exception;
    boolean marketOpen() throws Exception;
    void refresh() throws Exception;
    List<Stock> stocks();
}
