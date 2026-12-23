package io.github.tarka1939.mysite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * pom.xml may override versions Spring Boot's parent manages, to take a library past an
 * advisory before the parent does (#272). An override outlives its reason silently, and worse
 * than its npm counterpart: a Maven version property pins rather than sets a floor, so once the
 * parent moves past it, it holds the library <em>back</em>. So each override is listed here with
 * the version that fixes its advisories, and this class fails in the build that makes one
 * unnecessary -- the one that upgrades the parent -- saying to delete it. The frontend's
 * {@code dependency-overrides.spec.ts} does the same for package.json.
 *
 * <p>"What the parent would manage" is read from the {@code spring-boot-dependencies} pom in the
 * local Maven repository, whose path surefire passes in. The overrides replace the parent's
 * values in the effective model, so nothing on the test classpath remembers them.
 *
 * <p>A literal {@code <version>} on a dependency, a plugin or a BOM import pins just as a property
 * does, but out of this list's sight. So pom.xml is held to the versions this class knows about,
 * too.
 */
class DependencyOverridesTest {

    /**
     * @param property the version property pom.xml sets
     * @param fixedIn the lowest version that fixes every advisory the override exists for
     * @param reason the issue and advisories, for the failure message
     * @param inUse every version of the library actually on the classpath
     */
    record VersionOverride(String property, String fixedIn, String reason, Supplier<List<String>> inUse) {
        @Override
        public String toString() {
            return property;
        }
    }

    /**
     * Empty since #352. Boot 4.1.3 manages Tomcat 11.0.27 and Jackson 3.1.8, past the two #272
     * added, and this class's still-needed check failed for both and said so. Each was:
     * {@code tomcat.version}, fixed in 11.0.25 (GHSA-h3x4-894j-xpx5, GHSA-9xv2-5v5q-p794 and
     * GHSA-gcx9-497g-6cp6), read back with {@code org.apache.catalina.util.ServerInfo};
     * {@code jackson-bom.version}, fixed in 3.1.7 (nine advisories against jackson-core and
     * jackson-databind 3.1.4), read back from each module's {@code PackageVersion}. A new override
     * goes here the same way, or the first test below fails.
     */
    static final List<VersionOverride> OVERRIDES = List.of();

    static Stream<VersionOverride> overrides() {
        return OVERRIDES.stream();
    }

    @Test
    void theOverridesAreExactlyTheOnesListedHere_soEachHasAStatedReasonToBeRemoved() {
        Map<String, String> managed = parentManaged();
        List<String> declared = properties(pom("project.pom")).keySet().stream()
            .filter(managed::containsKey)
            .sorted()
            .toList();

        assertThat(declared)
            .as("pom.xml properties that override a version the Spring Boot parent manages")
            .containsExactlyElementsOf(OVERRIDES.stream().map(VersionOverride::property).sorted().toList());
    }

    /**
     * Each {@code <version>} element, named by what it versions. Besides the project's own and the
     * parent's, the two expected are the Spring Modulith BOM's and the Anthropic SDK's (#360),
     * neither of which Spring Boot manages.
     */
    @Test
    void pomPinsNoVersionOutsideItsProperties_soNoOverrideHidesFromThisList() {
        NodeList versions = document(pom("project.pom")).getElementsByTagName("version");
        List<String> pinned = new ArrayList<>();
        for (int i = 0; i < versions.getLength(); i++) {
            Element owner = (Element) versions.item(i).getParentNode();
            pinned.add(owner.getTagName() + " " + childText(owner, "artifactId"));
        }

        assertThat(pinned)
            .as("what pom.xml gives a <version>. Anything new here pins a version as an override "
                + "does: manage it through a property the parent defines, or list it here with "
                + "its reason")
            .containsExactlyInAnyOrder(
                "project mysite-backend",
                "parent spring-boot-starter-parent",
                "dependency spring-modulith-bom",
                "dependency anthropic-java");
    }

    @Test
    void atLeast_acceptsTomcatsFourthPart_andRefusesAQualifier() {
        assertThat(atLeast("11.0.26.0", "11.0.25")).isTrue();
        assertThat(atLeast("3.1.7", "3.1.7")).isTrue();
        assertThat(atLeast("3.1.6", "3.1.7")).isFalse();
        assertThat(atLeast("3.10.0", "3.9.9")).isTrue();
        assertThatIllegalArgumentException().isThrownBy(() -> atLeast("3.1.7-rc1", "3.1.7"));
        assertThatIllegalArgumentException().isThrownBy(() -> atLeast("11.0.25-M1", "11.0.25"));
    }

    // allowZeroInvocations: JUnit otherwise fails a parameterized test that runs no case, and with
    // no override there is none to run. The first test above still holds the list to pom.xml.
    @ParameterizedTest(name = "{0}", allowZeroInvocations = true)
    @MethodSource("overrides")
    void eachOverride_leavesNoVersionOlderThanItsFix(VersionOverride override) {
        assertThat(override.inUse().get())
            .as("%s on the classpath, which must be at least %s (%s)", override.property(),
                override.fixedIn(), override.reason())
            .allMatch(version -> atLeast(version, override.fixedIn()));
    }

    @ParameterizedTest(name = "{0}", allowZeroInvocations = true)
    @MethodSource("overrides")
    void eachOverride_isStillNeeded(VersionOverride override) {
        String parentVersion = parentManaged().get(override.property());

        assertThat(parentVersion)
            .as("the Spring Boot parent no longer manages %s, so the override does nothing; "
                + "delete it from pom.xml and from OVERRIDES in this file", override.property())
            .isNotNull();
        assertThat(atLeast(parentVersion, override.fixedIn()))
            .as("the Spring Boot parent now manages %s %s, which already includes the fix in %s. "
                + "Delete the property from pom.xml and from OVERRIDES in this file: left in, it "
                + "pins the library and will hold it back the next time the parent moves.",
                override.property(), parentVersion, override.fixedIn())
            .isFalse();
    }

    private static Map<String, String> parentManaged() {
        return properties(pom("spring-boot.dependencies-pom"));
    }

    /** A path surefire passes in from pom.xml; throws rather than guessing when run outside Maven. */
    private static Path pom(String systemProperty) {
        String value = System.getProperty(systemProperty);
        if (value == null) {
            throw new IllegalStateException(systemProperty + " is not set. Run this through Maven "
                + "(mvn test), whose surefire configuration in pom.xml sets it.");
        }
        Path path = Path.of(value);
        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException(systemProperty + " names " + path + ", which does not exist");
        }
        return path;
    }

    /**
     * The direct children of {@code <project><properties>}. Only the top-level block: a
     * profile's {@code <properties>} applies only when the profile does.
     */
    private static Map<String, String> properties(Path pom) {
        Map<String, String> properties = new TreeMap<>();
        for (Node section = document(pom).getFirstChild(); section != null; section = section.getNextSibling()) {
            if (section instanceof Element element && element.getTagName().equals("properties")) {
                for (Node p = element.getFirstChild(); p != null; p = p.getNextSibling()) {
                    if (p instanceof Element property) {
                        properties.put(property.getTagName(), property.getTextContent().trim());
                    }
                }
            }
        }
        return properties;
    }

    /** The pom's {@code <project>} element. */
    private static Element document(Path pom) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return factory.newDocumentBuilder().parse(pom.toFile()).getDocumentElement();
        } catch (Exception e) {
            throw new IllegalStateException("could not read " + pom, e);
        }
    }

    /** The text of {@code parent}'s direct child {@code name}, or "" when it has none. */
    private static String childText(Element parent, String name) {
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && element.getTagName().equals(name)) {
                return element.getTextContent().trim();
            }
        }
        return "";
    }

    private static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)(?:\\.0)?");

    /**
     * Compares {@code x.y.z} versions, allowing the {@code .0} fourth part Tomcat reports itself
     * with ({@code 11.0.26.0}). Throws on anything else rather than guessing: a qualifier such as
     * {@code -M1} or {@code -rc1} sorts <em>before</em> the release it names, so reading only the
     * numbers would count a milestone as the fix.
     */
    static boolean atLeast(String version, String floor) {
        int[] a = parse(version);
        int[] b = parse(floor);
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) {
                return a[i] > b[i];
            }
        }
        return true;
    }

    private static int[] parse(String version) {
        Matcher m = VERSION.matcher(version);
        if (!m.matches()) {
            throw new IllegalArgumentException("not a plain x.y.z version: " + version);
        }
        return new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))};
    }
}
