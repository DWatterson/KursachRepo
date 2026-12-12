package obfuscator;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Точка запуска консольного обфускатора. */
public class Main {
    /** Вывод сообщений запуска и ошибок. */
    private static final Logger LOG = LogManager.getLogger(Main.class);

    /** Служебный конструктор класса точки входа. */
    private Main() {
    }

    /**
     * Проверяет аргументы, запускает обработку и сообщает об ошибках.
     *
     * @param args пути к входным файлам Java
     */
    public static void main(String[] args) {
        try {
            List<Path> files = inputFiles(args);
            Path output = new JavaObfuscator().obfuscate(files);
            LOG.info("Обработано файлов: {}. Результат: {}", files.size(), output);
        } catch (IOException | RuntimeException error) {
            LOG.error("{}", error.getMessage() == null ? error.toString() : error.getMessage());
            System.exit(1);
        }
    }

    /**
     * Собирает список входных файлов и проверяет, что их можно прочитать.
     *
     * @param args аргументы командной строки
     * @return абсолютные пути в порядке передачи
     * @throws IOException если входной файл недоступен
     */
    private static List<Path> inputFiles(String[] args) throws IOException {
        if (args.length == 0) {
            throw new IllegalArgumentException("Запуск: java -jar obfuscator.jar <файл.java> [<файл.java> ...]");
        }
        List<Path> files = Arrays.stream(args)
                .map(argument -> Path.of(argument).toAbsolutePath().normalize())
                .distinct()
                .toList();
        for (Path file : files) {
            if (!file.toString().endsWith(".java") || !Files.isRegularFile(file)
                    || !Files.isReadable(file)) {
                throw new IOException("Ожидался доступный файл .java: " + file);
            }
        }
        return files;
    }
}
