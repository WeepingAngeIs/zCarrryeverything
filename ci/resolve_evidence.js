// Runs only inside actions/github-script on the existing free hosted workflow.
// Select exact original artifacts, never previous consolidated batches.
module.exports = async ({ github, context, core }) => {
  const fs = require('fs');
  const cp = require('child_process');
  const evidenceOnly = process.env.CARRY_EVIDENCE_ONLY === 'true';
  const pinned = evidenceOnly ? JSON.parse(fs.readFileSync('ci/evidence-source.json', 'utf8')) : null;
  const runId = pinned ? pinned.runId : context.runId;
  const repo = context.repo;
  const { data: sourceRun } = await github.rest.actions.getWorkflowRun({ ...repo, run_id: runId });
  if (pinned && sourceRun.head_sha !== pinned.commit) throw new Error('Pinned evidence commit mismatch');
  const legacyRuns = new Set(['46515225082', '46520685887', '46532127374', '46536118185']);
  let targetBaseline = null;
  if (pinned) {
    try {
      targetBaseline = JSON.parse(cp.execFileSync('git', ['show', pinned.commit + ':ci/target-baseline.json'],
        { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }));
    } catch (error) {
      if (!legacyRuns.has(String(runId))) throw new Error('The tested source is missing its target baseline: ' + error.message);
    }
  } else {
    targetBaseline = JSON.parse(fs.readFileSync('ci/target-baseline.json', 'utf8'));
  }
  if (pinned) {
    // Packaging may change documentation and observation code, not the tested
    // production sources, dependency inputs or Gradle wrapper.
    cp.execFileSync('git', ['diff', '--exit-code', pinned.commit, 'HEAD', '--',
      'src/main', 'build.gradle', 'build.gradle.kts', 'gradle.properties',
      'settings.gradle', 'settings.gradle.kts', 'gradle', 'gradlew', 'gradlew.bat',
      'ci/target-baseline.json', 'ci/setup_java.py'],
      { stdio: 'pipe' });
  }
  const compatibilityProfiles = targetBaseline ? ['carryonTest', 'opacTest'] : ['carryonTest', 'ftbTest', 'opacTest'];
  const all = await github.paginate(github.rest.actions.listWorkflowRunArtifacts,
    { ...repo, run_id: runId, per_page: 100 });
  const allowed = new Set(['evidence', 'verified-jar', 'visual-evidence', 'house-visual-evidence',
    ...compatibilityProfiles].map(kind => 'carryeverything-' + kind + '-' + runId));
  const groups = new Map();
  for (const artifact of all) {
    if (artifact.expired || !allowed.has(artifact.name)) continue;
    if (!groups.has(artifact.name)) groups.set(artifact.name, []);
    groups.get(artifact.name).push(artifact);
  }
  const selected = [];
  const superseded = [];
  for (const name of [...allowed].sort()) {
    const matches = groups.get(name) || [];
    // IDs are opaque. The verified retry has a smaller ID than its predecessor.
    matches.sort((a, b) => Date.parse(b.created_at) - Date.parse(a.created_at) || b.id - a.id);
    const chosen = pinned ? matches.find(a => a.id === pinned.artifacts[name]) : matches[0];
    if (!chosen) {
      if (pinned) throw new Error('Missing pinned artifact: ' + name);
      continue; // Failed build jobs may have only their failure logs.
    }
    if (chosen.workflow_run && chosen.workflow_run.head_sha !== sourceRun.head_sha)
      throw new Error('Artifact source commit mismatch: ' + name);
    selected.push(chosen);
    superseded.push(...matches.filter(a => a.id !== chosen.id));
  }
  const jobs = await github.paginate(github.rest.actions.listJobsForWorkflowRun,
    { ...repo, run_id: runId, filter: 'latest', per_page: 100 });
  const outcome = name => jobs.find(job => job.name === name)?.conclusion || 'unknown';
  const compatibilityResults = Object.fromEntries(compatibilityProfiles.map(p => [p, outcome('compatibility (' + p + ')')]));
  const compatibility = Object.values(compatibilityResults);
  const outcomes = {
    verify: outcome('verify'), visual: outcome('rendered_clients'), houseVisual: outcome('rendered_houses'),
    compatibility: compatibility.every(v => v === 'success') ? 'success'
      : compatibility.includes('failure') ? 'failure' : 'incomplete'
  };
  if (pinned && Object.values(outcomes).some(value => value !== 'success'))
    throw new Error('Evidence-only collection requires completed successful gameplay jobs');
  const metadata = {
    sourceRunId: String(runId), sourceCommit: sourceRun.head_sha, sourceRunAttempt: sourceRun.run_attempt,
    sourceRunConclusion: sourceRun.conclusion, packagingOnly: evidenceOnly, jobs: outcomes,
    targetBaseline, runtimeProofRequired: targetBaseline !== null,
    compatibilityProfiles: compatibilityResults,
    targetBaselineSource: targetBaseline ? { file: 'ci/target-baseline.json', commit: sourceRun.head_sha } : null,
    preservedFailedStartupArtifact: pinned ? pinned.preservedFailedStartupArtifact || null : null,
    sourceJobDetails: jobs.filter(j => j.name !== 'evidence_batch').map(j => ({
      id: j.id, name: j.name, status: j.status, conclusion: j.conclusion, html_url: j.html_url
    })),
    selectedArtifacts: selected.map(a => ({
      id: a.id, name: a.name, created_at: a.created_at, size_in_bytes: a.size_in_bytes, digest: a.digest
    })),
    supersededArtifacts: superseded.map(a => ({
      id: a.id, name: a.name, created_at: a.created_at, digest: a.digest
    })),
    selectionRule: pinned ? 'Exact previously inspected artifact IDs from ci/evidence-source.json'
      : 'Newest creation time for each allowed component artifact; consolidated batches are excluded'
  };
  fs.mkdirSync('build/evidence-batch', { recursive: true });
  fs.writeFileSync('build/evidence-batch/SOURCE.json', JSON.stringify(metadata, null, 2) + '\n');
  core.setOutput('run_id', String(runId));
  core.setOutput('artifact_ids', selected.map(a => a.id).join(','));
  core.setOutput('failed_startup_id', pinned ? String(pinned.preservedFailedStartupArtifact || '') : '');
  core.info('Selected ' + selected.length + ' original component artifacts from run ' + runId);
};
