package obfuscator;

import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.IBinding;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.IVariableBinding;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.MemberValuePair;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.ProvidesDirective;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.RecordDeclaration;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.SimpleType;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.UsesDirective;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** Связывает объявления с новыми именами и учитывает имена, которые надо сохранить. */
final class RenamePlan extends ASTVisitor {
    /** Новые имена по ключам объявлений. */
    private final Map<String, String> names = new HashMap<>();
    /** Объявления в порядке обхода исходников. */
    private final Map<String, IBinding> declarations = new LinkedHashMap<>();
    /** Типы по полному имени для ссылок в module-info.java. */
    private final Map<String, ITypeBinding> declaredTypes = new HashMap<>();
    /** Имена, занятые исходным кодом или ранее назначенными заменами. */
    private final Set<String> occupied = new HashSet<>();
    /** Объявления, для которых нужно сохранить имена. */
    private final Set<String> fixed = new HashSet<>();
    /** Новое имя для каждого набора одноимённых методов. */
    private final Map<String, String> methodNames = new HashMap<>();
    /** Ключи компонентов record, объявленных в заголовках. */
    private final Map<String, String> recordComponents = new HashMap<>();
    /** Счётчики новых имён для трёх видов объявлений. */
    private final Map<String, Integer> counters = new HashMap<>();

    /**
     * Собирает объявления, а затем назначает новые имена.
     *
     * @param sources файлы одного запуска
     */
    RenamePlan(List<SourceFile> sources) {
        sources.forEach(source -> source.unit().accept(this));
        declarations.forEach(this::assignName);
    }

    /**
     * Возвращает новое имя узла по его связи с объявлением.
     *
     * @param node имя в дереве
     * @return новое имя или null, если имя сохраняется
     */
    String newName(SimpleName node) {
        if (node.getParent() instanceof SimpleType type && type.isVar()) {
            return null;
        }
        if (node.getParent() instanceof MemberValuePair pair && pair.getName() == node
                && pair.resolveMemberValuePairBinding() != null) {
            return newName(pair.resolveMemberValuePairBinding().getMethodBinding());
        }
        IBinding binding = node.resolveBinding();
        return newName(binding == null ? moduleType(node) : binding);
    }

    /**
     * Разрешает полное имя типа в директиве uses или provides.
     *
     * @param node имя из синтаксического дерева
     * @return объявленный во входных файлах тип или null
     */
    private ITypeBinding moduleType(SimpleName node) {
        Name name = node.getParent() instanceof QualifiedName qualified && qualified.getName() == node
                ? qualified : node;
        ASTNode directive = name.getParent();
        while (directive instanceof QualifiedName) {
            directive = directive.getParent();
        }
        if (directive instanceof UsesDirective || directive instanceof ProvidesDirective) {
            return declaredTypes.get(name.getFullyQualifiedName());
        }
        return null;
    }

    /**
     * Ищет назначенное имя для привязки объявления или ссылки.
     *
     * @param binding привязка узла
     * @return новое имя или null, если имя сохраняется
     */
    String newName(IBinding binding) {
        return names.get(key(binding));
    }

    /**
     * Собирает имена в исходнике и запоминает объявления.
     *
     * @param node имя в дереве
     * @return true, чтобы продолжить обход
     */
    @Override
    public boolean visit(SimpleName node) {
        occupied.add(node.getIdentifier());
        IBinding binding = node.resolveBinding();
        if (node.isDeclaration() && binding != null) {
            collectDeclaration(binding);
        }
        return true;
    }

    /**
     * Связывает объявления компонентов record с их полями и методами доступа.
     *
     * @param node объявление record
     * @return true, чтобы продолжить обход компонентов и тела
     */
    @Override
    public boolean visit(RecordDeclaration node) {
        ITypeBinding type = node.resolveBinding();
        if (type != null) {
            collectDeclaration(type);
            List<?> components = node.recordComponents();
            components.stream().map(SingleVariableDeclaration.class::cast)
                    .map(SingleVariableDeclaration::resolveBinding)
                    .filter(binding -> binding != null)
                    .forEach(binding -> recordComponents.put(binding.getKey(), componentKey(type, binding.getName())));
            Arrays.stream(type.getDeclaredMethods()).filter(this::isRecordAccessor).forEach(this::markOverrides);
        }
        return true;
    }

    /**
     * Учитывает привязанные к импорту имена, чтобы исходный импорт остался рабочим.
     *
     * @param node объявление импорта
     * @return false, чтобы пропустить обычный сбор внутри импорта
     */
    @Override
    public boolean visit(ImportDeclaration node) {
        node.getName().accept(new ASTVisitor() {
            /**
             * Запоминает имя, связанное с импортированным типом или членом.
             *
             * @param name часть имени в импорте
             * @return true, чтобы продолжить обход имени импорта
             */
            @Override
            public boolean visit(SimpleName name) {
                occupied.add(name.getIdentifier());
                fixed.add(key(name.resolveBinding()));
                return true;
            }
        });
        fixed.add(key(node.resolveBinding()));
        if (node.isStatic() && !node.isOnDemand() && node.getName() instanceof QualifiedName name
                && name.getQualifier().resolveBinding() instanceof ITypeBinding owner) {
            keepStaticMembers(owner, name.getName().getIdentifier());
        }
        return false;
    }

    /**
     * Сохраняет точку входа, нативные методы и имена переопределений.
     *
     * @param node объявление метода
     * @return true, чтобы продолжить обход метода
     */
    @Override
    public boolean visit(MethodDeclaration node) {
        IMethodBinding method = node.resolveBinding();
        if (method == null || method.isConstructor()) {
            return true;
        }
        if (isMain(method) || Modifier.isNative(method.getModifiers())) {
            fixed.add(key(method));
        }
        markOverrides(method);
        return true;
    }

    /**
     * Запоминает объявление, если оно относится к типу, методу или переменной.
     *
     * @param binding привязка объявления
     */
    private void collectDeclaration(IBinding binding) {
        switch (binding.getKind()) {
            case IBinding.TYPE -> {
                ITypeBinding type = (ITypeBinding) binding;
                if (!type.isTypeVariable()) {
                    declarations.putIfAbsent(key(type), type);
                    declaredTypes.put(type.getQualifiedName(), type);
                }
            }
            case IBinding.METHOD -> {
                IMethodBinding method = (IMethodBinding) binding;
                if (!method.isConstructor()) {
                    declarations.putIfAbsent(key(method), method);
                }
            }
            case IBinding.VARIABLE -> declarations.putIfAbsent(key(binding), binding);
            default -> {
            }
        }
    }

    /**
     * Назначает имя для одного подходящего объявления.
     *
     * @param key ключ объявления
     * @param binding привязка объявления
     */
    private void assignName(String key, IBinding binding) {
        if (fixed.contains(key)) {
            return;
        }

        String name = switch (binding.getKind()) {
            case IBinding.TYPE -> nextName("C");
            case IBinding.METHOD -> methodNames.computeIfAbsent(binding.getName(), old -> nextName("m"));
            default -> nextName("v");
        };
        names.put(key, name);
    }

    /**
     * Сохраняет члены, доступные через один статический импорт.
     *
     * @param owner тип, указанный в импорте
     * @param name имя импортируемых членов, включая перегрузки
     */
    private void keepStaticMembers(ITypeBinding owner, String name) {
        Stream.concat(Stream.of(owner), parentTypes(owner)).distinct()
                .flatMap(type -> Stream.of(type.getDeclaredMethods(), type.getDeclaredFields(),
                        type.getDeclaredTypes()).flatMap(Arrays::stream))
                .filter(member -> name.equals(member.getName()) && Modifier.isStatic(member.getModifiers()))
                .forEach(member -> fixed.add(key(member)));
    }

    /**
     * Возвращает ключ исходного объявления, в том числе для обобщённых типов.
     *
     * @param binding привязка узла
     * @return ключ объявления или null для неизвестного имени
     */
    private String key(IBinding binding) {
        if (binding instanceof ITypeBinding type) {
            return type.getTypeDeclaration().getKey();
        }
        if (binding instanceof IMethodBinding method) {
            if (isRecordAccessor(method)) {
                return componentKey(method.getDeclaringClass(), method.getName());
            }
            return method.isConstructor() ? key(method.getDeclaringClass()) : method.getMethodDeclaration().getKey();
        }
        if (binding instanceof IVariableBinding variable) {
            return variableKey(variable.getVariableDeclaration());
        }
        return null;
    }

    /**
     * Возвращает общий ключ компонента для поля, параметра конструктора и заголовка.
     *
     * @param variable объявление переменной
     * @return ключ переменной или соответствующего компонента
     */
    private String variableKey(IVariableBinding variable) {
        ITypeBinding owner = variable.getDeclaringClass();
        if (owner != null && owner.isRecord() && variable.isField() && !Modifier.isStatic(variable.getModifiers())) {
            return componentKey(owner, variable.getName());
        }
        IMethodBinding method = variable.getDeclaringMethod();
        if (variable.isParameter() && method != null && method.isCanonicalConstructor()) {
            return componentKey(method.getDeclaringClass(), variable.getName());
        }
        return recordComponents.getOrDefault(variable.getKey(), variable.getKey());
    }

    /**
     * Определяет, является ли метод методом чтения компонента record.
     *
     * @param method привязка метода
     * @return true, если метод получает значение компонента
     */
    private boolean isRecordAccessor(IMethodBinding method) {
        ITypeBinding owner = method.getDeclaringClass();
        return owner != null && owner.isRecord() && !method.isConstructor() && method.getParameterTypes().length == 0
                && Arrays.stream(owner.getDeclaredFields()).anyMatch(field ->
                !Modifier.isStatic(field.getModifiers()) && field.getName().equals(method.getName()));
    }

    /**
     * Строит общий ключ компонента record.
     *
     * @param type тип record
     * @param name исходное имя компонента
     * @return ключ для всех представлений компонента
     */
    private String componentKey(ITypeBinding type, String name) {
        return key(type) + ":" + name;
    }

    /**
     * Проверяет стандартную точку входа Java 17.
     *
     * @param method привязка метода
     * @return true для public static void main(String[])
     */
    private boolean isMain(IMethodBinding method) {
        return method.getName().equals("main")
                && Modifier.isPublic(method.getModifiers())
                && Modifier.isStatic(method.getModifiers())
                && method.getReturnType().getName().equals("void")
                && method.getParameterTypes().length == 1
                && method.getParameterTypes()[0].getQualifiedName().equals("java.lang.String[]");
    }

    /**
     * Сохраняет пару имён, образующих переопределение.
     *
     * @param method объявленный метод
     */
    private void markOverrides(IMethodBinding method) {
        parentTypes(method.getDeclaringClass()).distinct()
                .flatMap(parent -> Arrays.stream(parent.getDeclaredMethods()))
                .forEach(parent -> {
                    occupied.add(parent.getName());
                    if (method.overrides(parent)) {
                        fixed.add(key(method));
                        fixed.add(key(parent));
                    }
                });
    }

    /**
     * Собирает супертипы и интерфейсы класса.
     *
     * @param type исходный тип
     * @return поток его предков
     */
    private Stream<ITypeBinding> parentTypes(ITypeBinding type) {
        Stream<ITypeBinding> parents = Stream.concat(Stream.ofNullable(type.getSuperclass()),
                Arrays.stream(type.getInterfaces()));
        return parents.flatMap(parent -> Stream.concat(Stream.of(parent), parentTypes(parent)));
    }

    /**
     * Подбирает свободное имя с указанным префиксом.
     *
     * @param prefix префикс по виду объявления
     * @return новое имя
     */
    private String nextName(String prefix) {
        String name;
        do {
            name = prefix + counters.merge(prefix, 1, Integer::sum);
        } while (!occupied.add(name));
        return name;
    }
}
