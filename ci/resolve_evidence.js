// Runs only inside actions/github-script on the existing free hosted workflow.
// Each component retains its own actual build/gameplay origin, including reuse.
module.exports = async ({ github, context, core }) => {
  const fs = require('fs');
  const cp = require('child_process');
  const evidenceOnly = process.env.CARRY_EVIDENCE_ONLY === 'true';
  const opacRecheck = process.env.CARRY_OPAC_RECHECK === 'true';
  if (evidenceOnly && opacRecheck) throw new Error('Evidence-only and OPAC-recheck modes are separate');
  const pinned = evidenceOnly ? JSON.parse(fs.readFileSync('ci/evidence-source.json', 'utf8')) : null;
  const reuse = opacRecheck ? JSON.parse(fs.readFileSync('ci/reuse-verification.json', 'utf8')) : null;
  const runId = pinned ? pinned.runId : context.runId;
  const repo = context.repo;
  const legacyRuns = new Set(['46515225082', '46520685887', '46532127374', '46536118185']);
  const kindJobs = {
    evidence: 'verify', 'verified-jar': 'verify', 'visual-evidence': 'rendered_clients',
    'house-visual-evidence': 'rendered_houses', carryonTest: 'compatibility (carryonTest)',
    opacTest: 'compatibility (opacTest)', ftbTest: 'compatibility (ftbTest)'
  };
  const cache = new Map();
  async function sourceRun(id) {
    const key = String(id);
    if (!cache.has(key)) {
      const [{ data: run }, artifacts, jobs] = await Promise.all([
        github.rest.actions.getWorkflowRun({ ...repo, run_id: id }),
        github.paginate(github.rest.actions.listWorkflowRunArtifacts, { ...repo, run_id: id, per_page: 100 }),
        github.paginate(github.rest.actions.listJobsForWorkflowRun, { ...repo, run_id: id, filter: 'latest', per_page: 100 })
      ]);
      cache.set(key, { run, artifacts, jobs });
    }
    return cache.get(key);
  }
  const anchor = await sourceRun(runId);
  if (pinned && anchor.run.head_sha !== pinned.commit) throw new Error('Pinned verification commit mismatch');
  function unchangedInputs(commit) {
    cp.execFileSync('git', ['diff', '--exit-code', commit, 'HEAD', '--',
      'src/main', 'build.gradle', 'build.gradle.kts', 'gradle.properties',
      'settings.gradle', 'settings.gradle.kts', 'gradle', 'gradlew', 'gradlew.bat',
      'ci/target-baseline.json', 'ci/setup_java.py'], { stdio: 'pipe' });
  }
  function baselineAt(commit, id) {
    try {
      return JSON.parse(cp.execFileSync('git', ['show', commit + ':ci/target-baseline.json'],
        { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }));
    } catch (error) {
      if (!legacyRuns.has(String(id))) throw new Error('The tested source is missing its target baseline: ' + error.message);
      return null;
    }
  }
  const targetBaseline = baselineAt(anchor.run.head_sha, runId);
  if (pinned) unchangedInputs(pinned.commit);
  const compatibilityProfiles = targetBaseline ? ['carryonTest', 'opacTest'] : ['carryonTest', 'ftbTest', 'opacTest'];
  const requiredKinds = ['evidence', 'verified-jar', 'visual-evidence', 'house-visual-evidence', ...compatibilityProfiles];
  let specifications;
  if (pinned && Array.isArray(pinned.components)) {
    specifications = pinned.components;
  } else if (reuse) {
    const previous = await sourceRun(reuse.runId);
    if (previous.run.head_sha !== reuse.commit) throw new Error('Reused verification commit mismatch');
    unchangedInputs(reuse.commit);
    const reusedKinds = requiredKinds.filter(kind => kind !== 'opacTest');
    if (Object.keys(reuse.artifacts).sort().join(',') !== [...reusedKinds].sort().join(','))
      throw new Error('OPAC recheck must reuse exactly the five successful original components');
    specifications = reusedKinds.map(kind => ({
      kind, runId: reuse.runId, commit: reuse.commit, artifactId: reuse.artifacts[kind],
      jobId: reuse.jobs[kindJobs[kind]], requireSuccess: true
    }));
    specifications.push({ kind: 'opacTest', runId, commit: anchor.run.head_sha });
  } else {
    specifications = requiredKinds.map(kind => ({
      kind, runId, commit: anchor.run.head_sha,
      artifactId: pinned ? pinned.artifacts['carryeverything-' + kind + '-' + runId] : undefined
    }));
  }
  if (specifications.length !== requiredKinds.length
      || new Set(specifications.map(spec => spec.kind)).size !== requiredKinds.length
      || specifications.some(spec => !requiredKinds.includes(spec.kind)))
    throw new Error('The component manifest must contain exactly one of every required kind');
  if (pinned?.components && specifications.some(spec => !Number.isSafeInteger(spec.artifactId) || !Number.isSafeInteger(spec.jobId)))
    throw new Error('Pinned components require exact artifact and job IDs');
  if (reuse && specifications.filter(spec => spec.kind !== 'opacTest')
      .some(spec => !Number.isSafeInteger(spec.artifactId) || !Number.isSafeInteger(spec.jobId)))
    throw new Error('Reused components require exact artifact and job IDs');

  const selected = [];
  const superseded = [];
  const componentJobs = new Map();
  const checkedCommits = new Set([anchor.run.head_sha]);
  async function resolveComponent(spec, preserveFailure = false) {
    if (!kindJobs[spec.kind]) throw new Error('Unknown evidence component kind: ' + spec.kind);
    const original = await sourceRun(spec.runId);
    if (original.run.head_sha !== spec.commit) throw new Error('Component source commit mismatch: ' + spec.kind);
    const historicalTarget = baselineAt(spec.commit, spec.runId);
    if (JSON.stringify(historicalTarget) !== JSON.stringify(targetBaseline))
      throw new Error('A reused component ran a different target baseline: ' + spec.kind);
    if (!checkedCommits.has(spec.commit)) {
      unchangedInputs(spec.commit);
      checkedCommits.add(spec.commit);
    }
    const job = spec.jobId === undefined ? original.jobs.find(item => item.name === kindJobs[spec.kind])
      : original.jobs.find(item => item.id === spec.jobId);
    if (!job || job.name !== kindJobs[spec.kind]) throw new Error('Missing exact component job: ' + spec.kind);
    if ((pinned || spec.requireSuccess) && !preserveFailure && job.conclusion !== 'success')
      throw new Error('Reused component job was not successful: ' + spec.kind);
    if (preserveFailure && (job.status !== 'completed' || job.conclusion === 'success'))
      throw new Error('Preserved failed attempt does not identify a completed non-success job');
    const origin = {
      kind: spec.kind, runId: String(spec.runId), commit: spec.commit,
      job: { id: job.id, name: job.name, status: job.status, conclusion: job.conclusion, url: job.html_url },
      reused: String(spec.runId) !== String(runId) || evidenceOnly
    };
    if (!preserveFailure) componentJobs.set(spec.kind, origin);
    const name = 'carryeverything-' + spec.kind + '-' + spec.runId;
    const matches = original.artifacts.filter(item => !item.expired && item.name === name)
      .sort((a, b) => Date.parse(b.created_at) - Date.parse(a.created_at) || b.id - a.id);
    const chosen = spec.artifactId === undefined ? matches[0] : matches.find(item => item.id === spec.artifactId);
    if (!chosen) {
      if (spec.artifactId !== undefined || pinned || preserveFailure || job.conclusion === 'success')
        throw new Error('Missing required original artifact: ' + name);
      return null;
    }
    if (chosen.workflow_run && chosen.workflow_run.head_sha !== spec.commit)
      throw new Error('Artifact belongs to a different commit: ' + name);
    const row = { id: chosen.id, name: chosen.name, created_at: chosen.created_at,
      size_in_bytes: chosen.size_in_bytes, digest: chosen.digest, source: origin };
    if (!preserveFailure) superseded.push(...matches.filter(item => item.id !== chosen.id).map(item => ({
      id: item.id, name: item.name, created_at: item.created_at, size_in_bytes: item.size_in_bytes,
      digest: item.digest, source: origin
    })));
    return row;
  }
  for (const spec of specifications) {
    const row = await resolveComponent(spec);
    if (row) selected.push(row);
  }
  const preservedFailures = [];
  for (const spec of (pinned?.preservedFailures || reuse?.preservedFailures || [])) {
    if (!Number.isSafeInteger(spec.artifactId) || !Number.isSafeInteger(spec.jobId))
      throw new Error('Preserved failure requires exact artifact and job IDs');
    const row = await resolveComponent(spec, true);
    row.directory = 'prior/failed-' + spec.kind + '-' + spec.runId + '-' + row.id;
    preservedFailures.push(row);
  }
  const expectedProductionJar = pinned?.productionJar || reuse?.productionJar || null;
  if ((reuse || pinned?.components) && (!expectedProductionJar
      || !/^[A-Za-z0-9_.-]+\.jar$/.test(expectedProductionJar.file)
      || !Number.isSafeInteger(expectedProductionJar.bytes) || expectedProductionJar.bytes <= 0
      || !/^[0-9a-f]{64}$/.test(expectedProductionJar.sha256)))
    throw new Error('Component reuse requires the inspected production JAR identity');
  const outcome = kind => componentJobs.get(kind)?.job.conclusion || 'unknown';
  const compatibilityResults = Object.fromEntries(compatibilityProfiles.map(profile => [profile, outcome(profile)]));
  const compatibility = Object.values(compatibilityResults);
  const outcomes = {
    verify: outcome('evidence'), visual: outcome('visual-evidence'), houseVisual: outcome('house-visual-evidence'),
    compatibility: compatibility.every(value => value === 'success') ? 'success'
      : compatibility.includes('failure') ? 'failure' : 'incomplete'
  };
  if (pinned && Object.values(outcomes).some(value => value !== 'success'))
    throw new Error('Evidence-only collection requires completed successful component jobs');
  const metadata = {
    sourceRunId: String(runId), sourceCommit: anchor.run.head_sha, sourceRunAttempt: anchor.run.run_attempt,
    sourceRunConclusion: anchor.run.conclusion, packagingOnly: evidenceOnly, targetedRecheck: opacRecheck,
    jobs: outcomes, compatibilityProfiles: compatibilityResults, targetBaseline,
    runtimeProofRequired: targetBaseline !== null, expectedProductionJar,
    productionSource: componentJobs.get('verified-jar'),
    targetBaselineSource: targetBaseline ? { file: 'ci/target-baseline.json', commit: anchor.run.head_sha } : null,
    preservedFailedStartupArtifact: pinned ? pinned.preservedFailedStartupArtifact || null : null,
    preservedFailures,
    sourceJobDetails: [...new Map([...componentJobs.values(), ...preservedFailures.map(row => row.source)]
      .map(origin => [origin.runId + ':' + origin.job.id, origin])).values()],
    selectedArtifacts: selected, supersededArtifacts: superseded,
    selectionRule: pinned?.components ? 'Exact original component artifact/job IDs, retaining each source run and commit'
      : pinned ? 'Exact previously inspected artifact IDs from ci/evidence-source.json'
        : opacRecheck ? 'Exact successful original components plus the current OPAC recheck; original failure preserved separately'
          : 'Newest creation time for each allowed component artifact; consolidated batches excluded'
  };
  fs.mkdirSync('build/evidence-batch', { recursive: true });
  fs.writeFileSync('build/evidence-batch/SOURCE.json', JSON.stringify(metadata, null, 2) + '\n');
  core.setOutput('run_id', String(runId));
  core.setOutput('artifact_ids', selected.map(artifact => artifact.id).join(','));
  core.setOutput('failed_startup_id', pinned ? String(pinned.preservedFailedStartupArtifact || '') : '');
  core.info('Selected ' + selected.length + ' original components with explicit source identities');
};
