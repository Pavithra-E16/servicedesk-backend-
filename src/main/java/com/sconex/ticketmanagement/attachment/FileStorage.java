package com.sconex.ticketmanagement.attachment;

import java.io.IOException;
import java.io.InputStream;

import org.springframework.core.io.Resource;

/** Replace the implementation to move content to cloud or object storage. */
public interface FileStorage {

    void store(String key, InputStream content) throws IOException;

    Resource load(String key);

    void delete(String key);
}
