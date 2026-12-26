package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.net.URISyntaxException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import urban_infrastructure.StructureMembers;

/// Holds the public surface of the exported packages to what another component can reach, and to
/// having a comment on every type of it. The packages are those of `component.json`.
final class ExportedSignaturesTest {
  /// The packages of the Engine and of Earthworks that a component reaches beside these.
  private static final List<String> REACHED =
      List.of(
          "java.",
          "org.assemblyengine.extension.api.",
          "org.assemblyengine.authoring.api.",
          "earthworks.authoring.");

  @Test
  void noPublicSignatureNamesATypeThatAnotherComponentCannotReach()
      throws IOException, URISyntaxException {
    Set<String> exports = exports();
    var leaks = new TreeSet<String>();
    for (Class<?> type : surface(exports)) {
      new Signatures(type, exports, leaks).check();
    }

    assertEquals(new TreeSet<String>(), leaks);
  }

  @Test
  void everyPublicTypeOfTheExportedPackagesHasAComment() throws IOException, URISyntaxException {
    var bare = new ArrayList<String>();
    for (Class<?> type : surface(exports())) {
      if (!commented(type)) {
        bare.add(type.getName());
      }
    }

    assertEquals(List.of(), bare);
  }

  private static Set<String> exports() throws IOException {
    String descriptor = Files.readString(Path.of("component.json")).replaceAll("\\s", "");
    Matcher lists = Pattern.compile("\"exports\":\\[([^\\]]*)\\]").matcher(descriptor);
    var exports = new TreeSet<String>();
    while (lists.find()) {
      for (String name : lists.group(1).split(",")) {
        exports.add(name.replace("\"", ""));
      }
    }
    assertTrue(exports.size() >= 3, exports.toString());
    return exports;
  }

  /// Every public type of the exported packages, nested ones included, from the classes of the
  /// engine part and of the authoring part.
  private static List<Class<?>> surface(Set<String> exports)
      throws IOException, URISyntaxException {
    var surface = new ArrayList<Class<?>>();
    var found = new HashSet<String>();
    for (Class<?> anchor : List.of(StructureMembers.class, StructureEdit.class)) {
      Path code = Path.of(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
      if (Files.isDirectory(code)) {
        collect(code, exports, surface, found);
      } else {
        try (FileSystem jar = FileSystems.newFileSystem(code)) {
          collect(jar.getPath("/"), exports, surface, found);
        }
      }
    }
    for (String exported : exports) {
      assertTrue(found.contains(exported), "no public type was found in " + exported);
    }
    return surface;
  }

  private static void collect(
      Path root, Set<String> exports, List<Class<?>> surface, Set<String> found) throws IOException {
    List<String> names;
    try (Stream<Path> files = Files.walk(root)) {
      names =
          files
              .map(file -> root.relativize(file).toString())
              .filter(file -> file.endsWith(".class") && !file.endsWith("-info.class"))
              .map(file -> file.substring(0, file.length() - 6).replace('/', '.'))
              .sorted()
              .toList();
    }
    for (String name : names) {
      int dot = name.lastIndexOf('.');
      if (dot < 0 || !exports.contains(name.substring(0, dot))) {
        continue;
      }
      Class<?> type = load(name);
      if (!type.isAnonymousClass()
          && !type.isLocalClass()
          && !type.isSynthetic()
          && visible(type)) {
        surface.add(type);
        found.add(type.getPackageName());
      }
    }
  }

  private static Class<?> load(String name) {
    try {
      return Class.forName(name, false, ExportedSignaturesTest.class.getClassLoader());
    } catch (ClassNotFoundException absent) {
      throw new AssertionError(absent);
    }
  }

  /// Whether code outside the package can name the type.
  private static boolean visible(Class<?> type) {
    for (Class<?> at = type; at != null; at = at.getEnclosingClass()) {
      if ((at.getModifiers() & (Modifier.PUBLIC | Modifier.PROTECTED)) == 0) {
        return false;
      }
    }
    return true;
  }

  /// Whether a `///` comment stands above the declaration of the type, past its annotations.
  private static boolean commented(Class<?> type) throws IOException {
    Class<?> top = type;
    while (top.getEnclosingClass() != null) {
      top = top.getEnclosingClass();
    }
    String part =
        top.getPackageName().equals(StructureMembers.class.getPackageName())
            ? "engine"
            : "authoring";
    List<String> lines =
        Files.readAllLines(
            Path.of(part, "src/main/java", top.getName().replace('.', '/') + ".java"));
    Pattern declaration =
        Pattern.compile(
            "^\\s*([a-z-]+\\s+)*(class|record|interface|enum|@interface)\\s+"
                + type.getSimpleName()
                + "\\b.*");
    for (int i = 0; i < lines.size(); i++) {
      if (declaration.matcher(lines.get(i)).matches()) {
        int above = i - 1;
        while (above >= 0 && lines.get(above).strip().startsWith("@")) {
          above--;
        }
        return above >= 0 && lines.get(above).strip().startsWith("///");
      }
    }
    throw new AssertionError("no declaration of " + type.getName() + " in its source");
  }

  /// The signatures of one type, as far as another component sees them.
  private static final class Signatures {
    private final Class<?> type;
    private final Set<String> exports;
    private final Set<String> leaks;
    private final Set<Type> seen = new HashSet<>();
    private String at;

    Signatures(Class<?> type, Set<String> exports, Set<String> leaks) {
      this.type = type;
      this.exports = exports;
      this.leaks = leaks;
    }

    void check() {
      at = type.getName();
      names(type.getGenericSuperclass());
      each(type.getGenericInterfaces());
      each(type.getTypeParameters());
      if (type.isSealed()) {
        each(type.getPermittedSubclasses());
      }
      if (type.isRecord()) {
        for (RecordComponent component : type.getRecordComponents()) {
          at = type.getName() + "#" + component.getName();
          names(component.getGenericType());
        }
      }
      for (Field field : type.getDeclaredFields()) {
        if (seen(field.getModifiers()) && !field.isSynthetic()) {
          at = type.getName() + "#" + field.getName();
          names(field.getGenericType());
        }
      }
      for (Constructor<?> constructor : type.getDeclaredConstructors()) {
        if (seen(constructor.getModifiers()) && !constructor.isSynthetic()) {
          at = type.getName() + "#<init>";
          signature(constructor);
        }
      }
      for (Method method : type.getDeclaredMethods()) {
        if (seen(method.getModifiers()) && !method.isSynthetic() && !method.isBridge()) {
          at = type.getName() + "#" + method.getName();
          names(method.getGenericReturnType());
          signature(method);
        }
      }
    }

    /// A public member, or a protected one of a type that another component could extend.
    private boolean seen(int modifiers) {
      return Modifier.isPublic(modifiers)
          || Modifier.isProtected(modifiers) && !Modifier.isFinal(type.getModifiers());
    }

    private void signature(Executable executable) {
      each(executable.getGenericParameterTypes());
      each(executable.getGenericExceptionTypes());
      each(executable.getTypeParameters());
    }

    private void each(Type[] types) {
      for (Type named : types) {
        names(named);
      }
    }

    private void names(Type named) {
      if (named == null || !seen.add(named) && !(named instanceof Class<?>)) {
        return;
      }
      switch (named) {
        case Class<?> plain -> plain(plain);
        case ParameterizedType generic -> {
          names(generic.getRawType());
          names(generic.getOwnerType());
          each(generic.getActualTypeArguments());
        }
        case GenericArrayType array -> names(array.getGenericComponentType());
        case WildcardType wildcard -> {
          each(wildcard.getUpperBounds());
          each(wildcard.getLowerBounds());
        }
        case TypeVariable<?> variable -> each(variable.getBounds());
        default -> throw new AssertionError("a type of an unknown sort: " + named);
      }
    }

    private void plain(Class<?> plain) {
      Class<?> element = plain;
      while (element.isArray()) {
        element = element.getComponentType();
      }
      if (element.isPrimitive()) {
        return;
      }
      String name = element.getName();
      boolean reached =
          exports.contains(element.getPackageName())
              || REACHED.stream().anyMatch(name::startsWith);
      if (!reached || !visible(element)) {
        leaks.add(at + " names " + name);
      }
    }
  }
}
