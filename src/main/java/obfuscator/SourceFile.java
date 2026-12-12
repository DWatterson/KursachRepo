package obfuscator;

import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.AbstractTypeDeclaration;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.SingleMemberAnnotation;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Исходный текст и дерево одного Java-файла.
 *
 * @param path путь исходника
 * @param text исходный текст
 * @param unit дерево от JDT
 */
record SourceFile(Path path, String text, CompilationUnit unit) {
    /**
     * Находит узлы с новыми именами и применяет замены справа налево.
     *
     * @param plan общий план имён для всех Java-файлов
     * @return преобразованный текст и новый путь
     */
    Result rename(RenamePlan plan) {
        List<Edit> edits = collectEdits(plan);
        StringBuilder changed = new StringBuilder(text);
        edits.stream().sorted(Comparator.comparingInt(Edit::start).thenComparingInt(Edit::end).reversed())
                .forEach(edit -> changed.replace(edit.start(), edit.end(), edit.name()));
        return new Result(path, outputPath(plan), changed.toString());
    }

    /**
     * Собирает точечные правки по дереву исходника.
     *
     * @param plan общий план имён для всех Java-файлов
     * @return правки с позициями в исходном тексте
     */
    private List<Edit> collectEdits(RenamePlan plan) {
        var visitor = new EditCollector(plan);
        unit.accept(visitor);
        return visitor.edits;
    }

    /**
     * Определяет имя файла и его расположение по пакету.
     *
     * @param plan общий план имён
     * @return путь относительно каталога результата
     */
    private Path outputPath(RenamePlan plan) {
        String name = path.getFileName().toString();
        List<?> types = unit.types();
        AbstractTypeDeclaration mainType = types.stream()
                .map(AbstractTypeDeclaration.class::cast)
                .filter(type -> Modifier.isPublic(type.getModifiers())
                        || name.equals(type.getName().getIdentifier() + ".java"))
                .findFirst()
                .orElse(types.isEmpty() ? null : (AbstractTypeDeclaration) types.get(0));
        String newName = mainType == null ? null : plan.newName(mainType.getName());
        String packagePath = unit.getPackage() == null ? ""
                : unit.getPackage().getName().getFullyQualifiedName().replace('.', '/');
        return Path.of(packagePath).resolve(newName == null ? name : newName + ".java");
    }

    /** Обходит имена и переводит их в замены текста. */
    private static class EditCollector extends ASTVisitor {
        /** Новые имена для дерева. */
        private final RenamePlan plan;
        /** Найденные замены. */
        private final List<Edit> edits = new ArrayList<>();

        /**
         * Создаёт обходчик одного дерева.
         *
         * @param plan общий план имён
         */
        EditCollector(RenamePlan plan) {
            this.plan = plan;
        }

        /**
         * Пропускает уже обработанные при планировании импорты.
         *
         * @param node объявление импорта
         * @return false, чтобы не менять имена внутри импорта
         */
        @Override
        public boolean visit(ImportDeclaration node) {
            return false;
        }

        /**
         * Добавляет новое явное имя элемента в сокращённую запись аннотации.
         *
         * @param node аннотация с одним неименованным значением
         * @return true, чтобы продолжить обход значения
         */
        @Override
        public boolean visit(SingleMemberAnnotation node) {
            var type = node.resolveTypeBinding();
            if (type != null) {
                Arrays.stream(type.getDeclaredMethods())
                        .filter(method -> method.getName().equals("value"))
                        .findFirst().map(plan::newName).ifPresent(name -> {
                            int start = node.getValue().getStartPosition();
                            edits.add(new Edit(start, start, name + " = "));
                        });
            }
            return true;
        }

        /**
         * Добавляет правку для связанного объявления или употребления имени.
         *
         * @param node имя в исходнике
         * @return true, чтобы продолжить обход
         */
        @Override
        public boolean visit(SimpleName node) {
            String name = plan.newName(node);
            if (name != null) {
                int start = node.getStartPosition();
                edits.add(new Edit(start, start + node.getLength(), name));
            }
            return true;
        }
    }

    /**
     * Одна замена идентификатора.
     *
     * @param start начало имени
     * @param end конец имени
     * @param name новое имя
     */
    private record Edit(int start, int end, String name) {
    }

    /**
     * Готовый к записи исходник.
     *
     * @param original старый путь
     * @param target новый относительный путь
     * @param text переписанный исходный текст
     */
    record Result(Path original, Path target, String text) {
    }
}
