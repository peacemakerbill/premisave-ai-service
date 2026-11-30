package com.premisave.ai.agent;

import com.premisave.ai.model.Attachment;
import com.premisave.ai.security.Principal;
import com.premisave.ai.store.LibraryStore;
import com.premisave.ai.util.AiException;
import com.premisave.ai.util.Ids;
import com.premisave.ai.util.Text;

import org.springframework.stereotype.Service;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Takes the files the person attaches: text files are read to text, pictures are kept for the model to see. Nothing else is accepted. */
@Service
public class AttachmentService {

    static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;
    static final int MAX_TEXT_BYTES = 2 * 1024 * 1024;
    static final int MAX_TEXT_CHARS = 200_000;

    private static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");
    private static final List<String> TEXT_EXTENSIONS = List.of("txt", "md", "csv", "tsv", "json", "xml", "html", "htm", "log", "yml", "yaml",
            "sql", "java", "py", "js", "ts", "dart", "kt", "go", "sh", "ini", "properties", "toml", "env", "conf", "css", "svg");

    private final LibraryStore library;

    public AttachmentService(LibraryStore library) {
        this.library = library;
    }

    public Attachment store(Principal who, String name, String contentType, byte[] bytes) {
        String fileName = Text.blank(name) ? "file" : name.replaceAll("[\\\\/\\r\\n]", "_");
        String type = Text.lower(contentType);
        int semi = type.indexOf(';');
        if (semi >= 0) {
            type = type.substring(0, semi).trim();
        }
        if (bytes == null || bytes.length == 0) {
            throw AiException.badRequest("That file is empty.");
        }
        Attachment a = new Attachment();
        a.id = Ids.uuid();
        a.userId = who.owner();
        a.name = Text.clip(fileName, 160);
        a.size = bytes.length;
        a.createdAt = Instant.now();
        if (type.equals("image/jpg")) {
            type = "image/jpeg";
        }
        if (IMAGE_TYPES.contains(type)) {
            if (bytes.length > MAX_IMAGE_BYTES) {
                throw new AiException(413, "TOO_LARGE", "Pictures can be up to 4 MB.");
            }
            a.contentType = type;
            a.dataBase64 = Base64.getEncoder().encodeToString(bytes);
        } else if (isText(type, fileName)) {
            if (bytes.length > MAX_TEXT_BYTES) {
                throw new AiException(413, "TOO_LARGE", "Text files can be up to 2 MB.");
            }
            a.contentType = type.isEmpty() ? "text/plain" : type;
            a.text = Text.clip(decode(bytes), MAX_TEXT_CHARS);
        } else {
            throw new AiException(415, "UNSUPPORTED", "Attach a picture (PNG, JPG, GIF, WebP) or a text file such as .txt, .csv, .json or .md. For a PDF or Word file, copy its text into a .txt file.");
        }
        return library.save(a);
    }

    static boolean isText(String type, String fileName) {
        if (type.startsWith("text/") || type.equals("application/json") || type.equals("application/xml") || type.equals("application/x-yaml")) {
            return true;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        return dot >= 0 && TEXT_EXTENSIONS.contains(lower.substring(dot + 1));
    }

    private static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw AiException.badRequest("That file is not text in UTF-8, so the agent cannot read it.");
        }
    }
}
