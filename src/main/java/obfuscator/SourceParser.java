package obfuscator;

import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.compiler.IProblem;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.FileASTRequestor;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** Разбирает Java-файлы одной группой и разрешает ссылки между ними. */
final class SourceParser extends FileASTRequestor {
    /** Деревья, переданные обработчику во время общего разбора. */
    private final Map<Path, CompilationUnit> units = new HashMap<>();

    /** Создаёт обработчик одного набора файлов. */
    SourceParser() {
    }

    /**
     * Читает исходники и строит их синтаксические деревья.
     *
     * @param files входные файлы в UTF-8
     * @return тексты исходников вместе с деревьями
     * @throws IOException если файл не читается или содержит ошибку компиляции
     */
    List<SourceFile> parse(List<Path> files) throws IOException {
        ASTParser parser = ASTParser.newParser(AST.getJLSLatest());
        Map<String, String> options = new HashMap<>();
        JavaCore.setComplianceOptions(JavaCore.VERSION_17, options);
        parser.setCompilerOptions(options);
        parser.setResolveBindings(true);
        parser.setEnvironment(classpath(), new String[0], new String[0], true);

        String[] paths = files.stream().map(Path::toString).toArray(String[]::new);
        String[] encodings = files.stream().map(file -> StandardCharsets.UTF_8.name()).toArray(String[]::new);
        parser.createASTs(paths, encodings, new String[0], this, null);

        var sources = new ArrayList<SourceFile>();
        for (Path file : files) {
            CompilationUnit unit = units.get(file);
            checkProblems(file, unit);
            sources.add(new SourceFile(file, Files.readString(file), unit));
        }
        return sources;
    }

    /**
     * Запоминает дерево, переданное JDT.
     *
     * @param sourceFilePath путь к исходнику
     * @param ast дерево файла
     */
    @Override
    public void acceptAST(String sourceFilePath, CompilationUnit ast) {
        units.put(Path.of(sourceFilePath), ast);
    }

    /**
     * Читает пути внешних зависимостей из переменной CLASSPATH.
     *
     * @return пути библиотек для анализа имён
     */
    private String[] classpath() {
        String value = System.getenv().getOrDefault("CLASSPATH", "");
        return Arrays.stream(value.split(Pattern.quote(File.pathSeparator)))
                .filter(entry -> !entry.isBlank())
                .map(entry -> Path.of(entry).toAbsolutePath().toString())
                .toArray(String[]::new);
    }

    /**
     * Сообщает о первой ошибке во входном файле.
     *
     * @param file путь к исходнику
     * @param unit дерево исходника от JDT
     * @throws IOException если исходник разобрать не удалось или в нём есть ошибка
     */
    private void checkProblems(Path file, CompilationUnit unit) throws IOException {
        if (unit == null) {
            throw new IOException("Не удалось разобрать файл: " + file);
        }
        // Разбор файлов вне IJavaProject не разрешает зависимости модулей.
        Optional<IProblem> error = Arrays.stream(unit.getProblems())
                .filter(IProblem::isError)
                .filter(problem -> unit.getModule() == null || (problem.getID() & IProblem.Syntax) != 0)
                .findFirst();
        if (error.isPresent()) {
            IProblem problem = error.get();
            throw new IOException(file + ":" + problem.getSourceLineNumber() + " " + problem.getMessage());
        }
    }
}
