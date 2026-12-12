package obfuscator;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.List;

/** Собирает общий план переименования и сохраняет обработанные исходники. */
final class JavaObfuscator {
    /** Вывод путей записанных файлов. */
    private static final Logger LOG = LogManager.getLogger(JavaObfuscator.class);

    /** Создаёт обфускатор. */
    JavaObfuscator() {
    }

    /**
     * Переименовывает объявления во всех входных файлах.
     *
     * @param files пути к исходным файлам
     * @return каталог переписанных исходников
     * @throws IOException если вход нельзя разобрать или результат нельзя сохранить
     */
    Path obfuscate(List<Path> files) throws IOException {
        List<SourceFile> sources = new SourceParser().parse(files);
        RenamePlan plan = new RenamePlan(sources);
        List<SourceFile.Result> results = sources.stream().map(source -> source.rename(plan)).toList();
        Path directory = outputDirectory();
        try {
            for (SourceFile.Result result : results) {
                save(directory, result);
            }
        } catch (IOException | RuntimeException error) {
            removeIncompleteOutput(directory);
            throw error;
        }
        return directory.toAbsolutePath();
    }

    /**
     * Создаёт новый каталог для результатов текущего запуска.
     *
     * @return путь к каталогу
     * @throws IOException если каталог создать не удалось
     */
    private Path outputDirectory() throws IOException {
        int number = 1;
        while (true) {
            Path directory = Path.of(number == 1 ? "obfuscated" : "obfuscated-" + number);
            try {
                return Files.createDirectory(directory);
            } catch (FileAlreadyExistsException ignored) {
                number++;
            }
        }
    }

    /**
     * Записывает один файл и логирует его новое имя.
     *
     * @param directory корневой каталог результата
     * @param result содержимое файла с исходным и новым путями
     * @throws IOException если результат нельзя записать
     */
    private void save(Path directory, SourceFile.Result result) throws IOException {
        Path target = directory.resolve(result.target());
        Files.createDirectories(target.getParent());
        Files.writeString(target, result.text(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        LOG.info("{} -> {}", result.original().getFileName(), target);
    }

    /**
     * Удаляет файлы текущего запуска при ошибке записи.
     *
     * @param directory каталог, созданный текущим запуском
     */
    private void removeIncompleteOutput(Path directory) {
        try (var paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } catch (IOException | RuntimeException error) {
            LOG.warn("Не удалось удалить незавершённый результат в {}", directory);
        }
    }
}
