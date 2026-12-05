package org.jahia.community.versionscleaner.graphql;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import org.jahia.api.Constants;
import org.jahia.community.versionscleaner.CleanCommand;
import org.jahia.community.versionscleaner.CleanerContext;
import org.jahia.modules.graphql.provider.dxm.security.GraphQLRequiresPermission;
import org.jahia.osgi.BundleUtils;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.content.JCRSessionWrapper;
import org.osgi.service.cm.Configuration;
import org.osgi.service.cm.ConfigurationAdmin;
import org.quartz.CronExpression;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import javax.jcr.Value;
import javax.jcr.version.VersionManager;
import java.util.Dictionary;
import java.util.Hashtable;
import java.util.regex.Pattern;

@GraphQLName("VersionsCleanerMutation")
@GraphQLDescription("Versions Cleaner mutations")
public class VersionsCleanerMutation {

    private static final Logger LOGGER = LoggerFactory.getLogger(VersionsCleanerMutation.class);
    private static final String CONFIG_PID = "org.jahia.community.versionscleaner";

    @GraphQLField
    @GraphQLName("run")
    @GraphQLDescription("Triggers a versions clean operation asynchronously. Returns false if a clean is already running.")
    @GraphQLRequiresPermission("versionsCleanerAdmin")
    @SuppressWarnings("java:S107")
    public Boolean run(
            @GraphQLName("nbVersionsToKeep")
            @GraphQLDescription("Number of versions to keep per history. Negative = skip non-orphan histories.")
            Long nbVersionsToKeep,

            @GraphQLName("deleteOrphanedVersions")
            @GraphQLDescription("Delete orphaned version histories")
            Boolean deleteOrphanedVersions,

            @GraphQLName("checkIntegrity")
            @GraphQLDescription("Report integrity problems of version references. Report-only unless checkIntegrityFix is also true.")
            Boolean checkIntegrity,

            @GraphQLName("checkIntegrityFix")
            @GraphQLDescription("When checkIntegrity is true, actually FIX problems (null dangling references / remove offending nodes) instead of only reporting. Opt-in; defaults to false (report-only).")
            Boolean checkIntegrityFix,

            @GraphQLName("reindexDefaultWorkspace")
            @GraphQLDescription("Reindex default workspace before cleaning")
            Boolean reindexDefaultWorkspace,

            @GraphQLName("forceConsistencyCheck")
            @GraphQLDescription("Run a consistency check of the search index after the reindexing. Ignored unless reindexDefaultWorkspace is true")
            Boolean forceConsistencyCheck,

            @GraphQLName("maxExecutionTimeInMs")
            @GraphQLDescription("Maximum execution time in milliseconds (0 = unlimited)")
            Long maxExecutionTimeInMs,

            @GraphQLName("pauseDuration")
            @GraphQLDescription("Pause duration in milliseconds between version deletions (0 = no pause)")
            Long pauseDuration,

            @GraphQLName("subtreePath")
            @GraphQLDescription("Restrict scan to a subtree of the version storage (relative path)")
            String subtreePath,

            @GraphQLName("forceRestartFromBeginning")
            @GraphQLDescription("Ignore the saved position and restart from the beginning of the tree")
            Boolean forceRestartFromBeginning) {

        if (CleanCommand.isRunning()) {
            LOGGER.info("Versions cleaner run requested but already running");
            return Boolean.FALSE;
        }

        final CleanerContext context = new CleanerContext()
                .setRunAsynchronously(Boolean.TRUE)
                .setNbVersionsToKeep(nbVersionsToKeep != null ? nbVersionsToKeep : -1L)
                .setDeleteOrphanedVersions(deleteOrphanedVersions != null ? deleteOrphanedVersions : Boolean.FALSE)
                .setCheckIntegrity(checkIntegrity != null ? checkIntegrity : Boolean.FALSE)
                .setFixIntegrity(checkIntegrityFix != null ? checkIntegrityFix : Boolean.FALSE)
                .setReindexDefaultWorkspace(reindexDefaultWorkspace != null ? reindexDefaultWorkspace : Boolean.FALSE)
                .setForceConsistencyCheck(forceConsistencyCheck != null ? forceConsistencyCheck : Boolean.FALSE)
                .setMaxExecutionTimeInMs(maxExecutionTimeInMs != null ? maxExecutionTimeInMs : 0L)
                .setPauseDuration(pauseDuration != null ? pauseDuration : 0L)
                .setSubtreePath(subtreePath)
                .setRestartFromLastPosition(forceRestartFromBeginning == null || !forceRestartFromBeginning);

        try {
            CleanCommand.execute(context);
            return Boolean.TRUE;
        } catch (RepositoryException e) {
            LOGGER.error("Failed to start versions cleaner", e);
            return Boolean.FALSE;
        }
    }

    private static final String TEST_NODE_PARENT = "/sites/systemsite/contents";
    private static final String TEST_NODE_PREFIX = "vc-test-";
    private static final Pattern TEST_NODE_SUFFIX = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    static final int MAX_TEST_VERSIONS = 100;

    static String testNodeName(String name) {
        if (name == null || !TEST_NODE_SUFFIX.matcher(name).matches()) {
            throw new IllegalArgumentException("Test node name must be 1 to 64 letters, digits, '-' or '_'");
        }
        return TEST_NODE_PREFIX + name;
    }

    static int testVersionCount(Integer versionCount) {
        final int count = versionCount != null ? versionCount : 1;
        if (count < 0 || count > MAX_TEST_VERSIONS) {
            throw new IllegalArgumentException("versionCount must be between 0 and " + MAX_TEST_VERSIONS);
        }
        return count;
    }

    @GraphQLField
    @GraphQLName("createTestVersions")
    @GraphQLDescription("Test helper: creates a versionable node and checks it in the given number of times. Returns the version history UUID, or null on error.")
    @GraphQLRequiresPermission("versionsCleanerAdmin")
    public String createTestVersions(
            @GraphQLName("name")
            @GraphQLDescription("Suffix appended to the test node name")
            String name,

            @GraphQLName("versionCount")
            @GraphQLDescription("Number of non-root versions to create")
            Integer versionCount) {

        final String nodeName = testNodeName(name);
        final int count = testVersionCount(versionCount);
        try {
            final JCRSessionWrapper session = JCRSessionFactory.getInstance()
                    .getCurrentSystemSession(Constants.EDIT_WORKSPACE, null, null);
            final JCRNodeWrapper parent = session.getNode(TEST_NODE_PARENT);

            if (parent.hasNode(nodeName)) {
                final JCRNodeWrapper existing = parent.getNode(nodeName);
                final VersionManager vm = session.getWorkspace().getVersionManager();
                final String existingPath = existing.getPath();
                if (!vm.isCheckedOut(existingPath)) {
                    vm.checkout(existingPath);
                }
                existing.remove();
                session.save();
            }

            final JCRNodeWrapper testNode = parent.addNode(nodeName, "jnt:contentList");
            session.save();

            final VersionManager vm = session.getWorkspace().getVersionManager();
            final String nodePath = testNode.getPath();

            for (int i = 0; i < count; i++) {
                if (i > 0) {
                    vm.checkout(nodePath);
                    testNode.setProperty("jcr:title", "Version " + i);
                    session.save();
                }
                vm.checkin(nodePath);
            }

            return vm.getVersionHistory(nodePath).getIdentifier();
        } catch (RepositoryException e) {
            LOGGER.error("Failed to create test versions", e);
            return null;
        }
    }

    @GraphQLField
    @GraphQLName("createReferencedOrphanHistory")
    @GraphQLDescription("Test helper: creates an orphaned version history (node A) whose frozen versions are"
            + " still referenced by a second node (B) via a hard REFERENCE captured in version storage."
            + " Node A is created, referenced by B, both are checked in, then A is removed so its history"
            + " becomes orphaned (frozen UUID absent from edit+live) yet still referenced. Returns A's"
            + " version history UUID, or null on error. Intended for automated tests only.")
    @GraphQLRequiresPermission("versionsCleanerAdmin")
    public String createReferencedOrphanHistory(
            @GraphQLName("name")
            @GraphQLDescription("Suffix appended to the test node names. Node A is 'vc-test-<name>',"
                    + " the referencing node B is 'vc-test-<name>-ref'.")
            String name) {

        final String nodeNameA = testNodeName(name);
        final String nodeNameB = nodeNameA + "-ref";
        try {
            final JCRSessionWrapper session = JCRSessionFactory.getInstance()
                    .getCurrentSystemSession(Constants.EDIT_WORKSPACE, null, null);
            final JCRNodeWrapper parent = session.getNode(TEST_NODE_PARENT);
            final VersionManager vm = session.getWorkspace().getVersionManager();

            removeIfPresent(session, vm, parent, nodeNameA);
            removeIfPresent(session, vm, parent, nodeNameB);

            // Node A: the future orphan. Create and check in once so it has a version history.
            final JCRNodeWrapper nodeA = parent.addNode(nodeNameA, "jnt:contentList");
            session.save();
            final String pathA = nodeA.getPath();
            vm.checkin(pathA);
            final String historyIdA = vm.getVersionHistory(pathA).getIdentifier();

            // Node B: a versionable holder carrying a HARD reference (weak=false) to A via the
            // vc:hardRef property (see definitions.cnd). Checked in so the reference value is
            // captured into B's frozen node in version storage.
            final JCRNodeWrapper nodeB = parent.addNode(nodeNameB, "jnt:vcTestReferenceHolder");
            final Value hardRef = session.getValueFactory().createValue(nodeA, false);
            nodeB.setProperty("vc:hardRef", hardRef);
            session.save();
            vm.checkin(nodeB.getPath());

            // Remove A so its versionable UUID is absent from edit (and it was never published to live),
            // making A's version history orphaned while B's frozen node still references A's frozen versions.
            final JCRNodeWrapper toRemove = parent.getNode(nodeNameA);
            if (!vm.isCheckedOut(toRemove.getPath())) {
                vm.checkout(toRemove.getPath());
            }
            toRemove.remove();
            session.save();

            return historyIdA;
        } catch (RepositoryException e) {
            LOGGER.error("Failed to create referenced orphan history", e);
            return null;
        }
    }

    private void removeIfPresent(JCRSessionWrapper session, VersionManager vm, JCRNodeWrapper parent, String nodeName)
            throws RepositoryException {
        if (!parent.hasNode(nodeName)) {
            return;
        }
        final JCRNodeWrapper existing = parent.getNode(nodeName);
        final String existingPath = existing.getPath();
        if (!vm.isCheckedOut(existingPath)) {
            vm.checkout(existingPath);
        }
        existing.remove();
        session.save();
    }

    @GraphQLField
    @GraphQLName("deleteTestNode")
    @GraphQLDescription("Test helper: removes the test node created by versionsCleanerCreateTestVersions.")
    @GraphQLRequiresPermission("versionsCleanerAdmin")
    public Boolean deleteTestNode(
            @GraphQLName("name")
            @GraphQLDescription("Same suffix used when creating the node")
            String name) {

        final String nodeName = testNodeName(name);
        try {
            final JCRSessionWrapper session = JCRSessionFactory.getInstance()
                    .getCurrentSystemSession(Constants.EDIT_WORKSPACE, null, null);
            final JCRNodeWrapper parent = session.getNode(TEST_NODE_PARENT);
            if (!parent.hasNode(nodeName)) {
                return Boolean.TRUE;
            }
            final JCRNodeWrapper node = parent.getNode(nodeName);
            final VersionManager vm = session.getWorkspace().getVersionManager();
            final String nodePath = node.getPath();
            if (!vm.isCheckedOut(nodePath)) {
                vm.checkout(nodePath);
            }
            node.remove();
            session.save();
            return Boolean.TRUE;
        } catch (RepositoryException e) {
            LOGGER.error("Failed to delete test node", e);
            return Boolean.FALSE;
        }
    }

    @GraphQLField
    @GraphQLName("setStartupDelay")
    @GraphQLDescription("Sets a one-shot startup delay (ms) applied before the next async run. Pass 0 to clear. Intended for automated tests only.")
    @GraphQLRequiresPermission("versionsCleanerAdmin")
    public Boolean setStartupDelay(
            @GraphQLName("delayMs")
            @GraphQLDescription("Delay in milliseconds (0 = clear)")
            Long delayMs) {
        CleanCommand.setStartupDelay(delayMs != null ? delayMs : 0L);
        return Boolean.TRUE;
    }

    @GraphQLField
    @GraphQLName("saveConfig")
    @GraphQLDescription("Saves the versions cleaner scheduled job configuration. A module restart is required for schedule changes to take effect.")
    @GraphQLRequiresPermission("versionsCleanerAdmin")
    @SuppressWarnings("java:S107")
    public Boolean saveConfig(
            @GraphQLName("disabled")
            @GraphQLDescription("Whether the scheduled cleanup job is disabled")
            Boolean disabled,

            @GraphQLName("cronExpression")
            @GraphQLDescription("Quartz cron expression for the scheduled cleanup")
            String cronExpression,

            @GraphQLName("nbVersionsToKeep")
            @GraphQLDescription("Number of versions to retain per non-orphaned history (-1 = skip)")
            Long nbVersionsToKeep,

            @GraphQLName("deleteOrphanedVersions")
            @GraphQLDescription("Whether to delete orphaned version histories")
            Boolean deleteOrphanedVersions,

            @GraphQLName("checkIntegrity")
            @GraphQLDescription("Whether to check and fix JCR reference integrity")
            Boolean checkIntegrity,

            @GraphQLName("reindexDefaultWorkspace")
            @GraphQLDescription("Whether to reindex the default workspace before cleaning")
            Boolean reindexDefaultWorkspace,

            @GraphQLName("forceConsistencyCheck")
            @GraphQLDescription("Whether to run a consistency check of the search index after the reindexing")
            Boolean forceConsistencyCheck,

            @GraphQLName("maxExecutionTimeInMs")
            @GraphQLDescription("Maximum execution time in milliseconds (0 = unlimited)")
            Long maxExecutionTimeInMs) {

        try {
            final ConfigurationAdmin configAdmin = BundleUtils.getOsgiService(ConfigurationAdmin.class, null);
            if (configAdmin == null) {
                return Boolean.FALSE;
            }
            final Configuration config = configAdmin.getConfiguration(CONFIG_PID, null);
            Dictionary<String, Object> props = config.getProperties();
            if (props == null) {
                props = new Hashtable<>();
            }
            if (disabled != null) {
                props.put("disabled", String.valueOf(disabled));
            }
            if (cronExpression != null && !cronExpression.isEmpty()) {
                if (!CronExpression.isValidExpression(cronExpression)) {
                    LOGGER.warn("Rejected invalid cron expression in versions cleaner saveConfig");
                    return Boolean.FALSE;
                }
                props.put("cronExpression", cronExpression);
            }
            if (nbVersionsToKeep != null) {
                props.put("nbVersionsToKeep", String.valueOf(nbVersionsToKeep));
            }
            if (deleteOrphanedVersions != null) {
                props.put("deleteOrphanedVersions", String.valueOf(deleteOrphanedVersions));
            }
            if (checkIntegrity != null) {
                props.put("checkIntegrity", String.valueOf(checkIntegrity));
            }
            if (reindexDefaultWorkspace != null) {
                props.put("reindexDefaultWorkspace", String.valueOf(reindexDefaultWorkspace));
            }
            if (forceConsistencyCheck != null) {
                props.put("forceConsistencyCheck", String.valueOf(forceConsistencyCheck));
            }
            if (maxExecutionTimeInMs != null) {
                props.put("maxExecutionTimeInMs", String.valueOf(maxExecutionTimeInMs));
            }
            config.update(props);
            return Boolean.TRUE;
        } catch (Exception e) {
            LOGGER.error("Failed to save versions cleaner configuration", e);
            return Boolean.FALSE;
        }
    }
}
