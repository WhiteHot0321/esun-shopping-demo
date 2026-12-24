package com.esun.shop.llm;

/** The support index has not been built yet, so an empty search result would not mean "no such information". */
public class KnowledgeIndexNotReadyException extends LlmException {
    public KnowledgeIndexNotReadyException() {
        super("The support knowledge index is not ready");
    }
}
