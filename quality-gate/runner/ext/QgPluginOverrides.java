package dev.qualitygate.runner;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;
import javax.inject.Named;
import javax.inject.Singleton;
import org.apache.maven.AbstractMavenLifecycleParticipant;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Quality Gate core extension (installed into ${maven.home}/lib/ext of the runner image).
 *
 * <p>Applies plugin settings that have no user property to the in-memory project model, so the target repository's
 * pom.xml is never modified. It is driven by properties (normally from the generated .qg/settings.xml profile):
 * <pre>
 *   qg.plugin.&lt;id&gt;.coordinates   = groupId:artifactId:version
 *   qg.plugin.&lt;id&gt;.dependencies  = g:a:v[,g:a:v...]   replace/add plugin dependencies (engine pins)
 *   qg.plugin.&lt;id&gt;.config.&lt;param&gt; = value            plugin configuration, wins over the pom
 * </pre>
 * Maven copies a declared plugin's dependencies onto goals invoked as {@code g:a:v:goal} from the command line, and
 * merges the plugin-level configuration into {@code default-cli} executions. Without qg.plugin.* properties this
 * extension does nothing.
 */
@Named("qg-plugin-overrides")
@Singleton
public class QgPluginOverrides extends AbstractMavenLifecycleParticipant {

    private static final Logger LOG = LoggerFactory.getLogger(QgPluginOverrides.class);
    private static final String PREFIX = "qg.plugin.";
    private static final String COORDINATES = ".coordinates";

    @Override
    public void afterProjectsRead(MavenSession session) {
        for (MavenProject project : session.getProjects()) {
            Properties props = new Properties();
            props.putAll(project.getProperties());
            props.putAll(session.getUserProperties());
            for (String id : ids(props)) {
                apply(project, id, props);
            }
        }
    }

    private static TreeSet<String> ids(Properties props) {
        TreeSet<String> ids = new TreeSet<>();
        for (String k : props.stringPropertyNames()) {
            if (k.startsWith(PREFIX) && k.endsWith(COORDINATES)) {
                ids.add(k.substring(PREFIX.length(), k.length() - COORDINATES.length()));
            }
        }
        return ids;
    }

    private static void apply(MavenProject project, String id, Properties props) {
        String base = PREFIX + id;
        String[] gav = props.getProperty(base + COORDINATES).trim().split(":");
        if (gav.length != 3) {
            throw new IllegalArgumentException(base + COORDINATES + " must be groupId:artifactId:version");
        }
        Build build = project.getBuild();
        if (build == null) {
            build = new Build();
            project.getModel().setBuild(build);
        }
        Plugin plugin = find(build.getPlugins(), gav[0], gav[1]);
        if (plugin == null) {
            plugin = new Plugin();
            plugin.setGroupId(gav[0]);
            plugin.setArtifactId(gav[1]);
            build.addPlugin(plugin);
        }
        plugin.setVersion(gav[2]);

        String deps = props.getProperty(base + ".dependencies", "").trim();
        if (!deps.isEmpty()) {
            for (String d : deps.split(",")) {
                setDependency(plugin, d.trim());
            }
        }

        String configPrefix = base + ".config.";
        Xpp3Dom overrides = new Xpp3Dom("configuration");
        for (String k : props.stringPropertyNames()) {
            if (k.startsWith(configPrefix)) {
                Xpp3Dom child = new Xpp3Dom(k.substring(configPrefix.length()));
                child.setValue(props.getProperty(k).trim());
                overrides.addChild(child);
            }
        }
        if (overrides.getChildCount() > 0) {
            plugin.setConfiguration(merge(overrides, (Xpp3Dom) plugin.getConfiguration()));
            for (PluginExecution e : plugin.getExecutions()) {
                if ("default-cli".equals(e.getId())) {
                    e.setConfiguration(merge(overrides, (Xpp3Dom) e.getConfiguration()));
                }
            }
        }
        build.flushPluginMap();
        LOG.info("[qg] {}: {} deps={} config={}", project.getArtifactId(), plugin.getKey() + ":" + gav[2], deps,
                overrides.getChildCount());
    }

    private static Xpp3Dom merge(Xpp3Dom dominant, Xpp3Dom recessive) {
        return Xpp3Dom.mergeXpp3Dom(new Xpp3Dom(dominant), recessive == null ? null : new Xpp3Dom(recessive));
    }

    private static Plugin find(List<Plugin> plugins, String g, String a) {
        for (Plugin p : plugins) {
            if (g.equals(p.getGroupId()) && a.equals(p.getArtifactId())) {
                return p;
            }
        }
        return null;
    }

    private static void setDependency(Plugin plugin, String coords) {
        String[] gav = coords.split(":");
        if (gav.length != 3) {
            throw new IllegalArgumentException("plugin dependency must be groupId:artifactId:version: " + coords);
        }
        List<Dependency> deps = new ArrayList<>(plugin.getDependencies());
        deps.removeIf(d -> gav[0].equals(d.getGroupId()) && gav[1].equals(d.getArtifactId()));
        Dependency d = new Dependency();
        d.setGroupId(gav[0]);
        d.setArtifactId(gav[1]);
        d.setVersion(gav[2]);
        deps.add(d);
        plugin.setDependencies(deps);
    }
}
