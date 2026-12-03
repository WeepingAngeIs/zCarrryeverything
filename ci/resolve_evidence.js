// Runs only inside actions/github-script on the existing free hosted workflow.
// Each component retains its own actual build/gameplay origin, including reuse.
module.exports = async ({ github, context, core }) => {
  const fs = require('fs');
  const cp = require('child_process');
  const evidenceOnly = process.env.CARRY_EVIDENCE_ONLY === 'true';
  const opacRecheck = process.env.CARRY_OPAC_RECHECK === 'true';
  const sizeGap = process.env.CARRY_SIZE_GAP === 'true';
  const branchGap = process.env.CARRY_BRANCH_GAP === 'true';
  const handoffGap = process.env.CARRY_HANDOFF_GAP === 'true';
  const hundredGap = process.env.CARRY_HUNDRED_GAP === 'true';
  const rootDisconnectGap = process.env.CARRY_ROOT_DISCONNECT_GAP === 'true';
  const spawnerGap = process.env.CARRY_SPAWNER_GAP === 'true';
  const selfDismountGap = process.env.CARRY_SELF_DISMOUNT_GAP === 'true';
  const capReleaseGap = process.env.CARRY_CAP_RELEASE_GAP === 'true';
  const capAudit = process.env.CARRY_CAP_AUDIT === 'true';
  if (capAudit && (!evidenceOnly || !selfDismountGap || capReleaseGap))
    throw new Error('Cap attempt audit only inspects preserved failure while reusing completed components');
  if (capReleaseGap && !selfDismountGap) throw new Error('Cap/release collection must retain the pinned self-dismount evidence');
  if (selfDismountGap && !spawnerGap) throw new Error('Self-dismount collection must retain the pinned spawner evidence');
  if (spawnerGap && !rootDisconnectGap) throw new Error('Spawner collection must retain the pinned root-disconnect evidence');
  if (rootDisconnectGap && !hundredGap) throw new Error('Root-disconnect collection must retain the pinned rendered-100 evidence');
  if (hundredGap && !handoffGap) throw new Error('Rendered-100 collection must retain the pinned handoff evidence');
  if (handoffGap && !branchGap) throw new Error('Handoff collection must retain the pinned branch evidence');
  if (branchGap && !sizeGap) throw new Error('Branch collection must retain the pinned size evidence');
  if (opacRecheck && (evidenceOnly || sizeGap)) throw new Error('OPAC-recheck mode is separate from evidence-only and size-gap modes');
  const pinned = evidenceOnly || sizeGap ? JSON.parse(fs.readFileSync('ci/evidence-source.json', 'utf8')) : null;
  const reuse = opacRecheck ? JSON.parse(fs.readFileSync('ci/reuse-verification.json', 'utf8')) : null;
  const sizeSource = sizeGap ? JSON.parse(fs.readFileSync('ci/size-gap-source.json', 'utf8')) : null;
  const sizePinned = sizeGap && (evidenceOnly || branchGap) ? JSON.parse(fs.readFileSync('ci/size-gap-evidence.json', 'utf8')) : null;
  const branchPinned = branchGap && (evidenceOnly || handoffGap) ? JSON.parse(fs.readFileSync('ci/branch-gap-evidence.json', 'utf8')) : null;
  const handoffPinned = handoffGap && (evidenceOnly || hundredGap) ? JSON.parse(fs.readFileSync('ci/handoff-gap-evidence.json', 'utf8')) : null;
  const hundredPinned = hundredGap && (evidenceOnly || rootDisconnectGap) ? JSON.parse(fs.readFileSync('ci/hundred-gap-evidence.json', 'utf8')) : null;
  const rootDisconnectRecord = rootDisconnectGap && fs.existsSync('ci/root-disconnect-gap-evidence.json')
    ? JSON.parse(fs.readFileSync('ci/root-disconnect-gap-evidence.json', 'utf8')) : null;
  const rootDisconnectPinned = rootDisconnectGap && (evidenceOnly || spawnerGap) ? rootDisconnectRecord : null;
  if (rootDisconnectGap && evidenceOnly && !Number.isSafeInteger(rootDisconnectPinned?.runId))
    throw new Error('Evidence-only root-disconnect collection requires a completed pinned component');
  const spawnerRecord = spawnerGap && fs.existsSync('ci/spawner-gap-evidence.json')
    ? JSON.parse(fs.readFileSync('ci/spawner-gap-evidence.json', 'utf8')) : null;
  const spawnerPinned = spawnerGap && (evidenceOnly || selfDismountGap) ? spawnerRecord : null;
  if (spawnerGap && evidenceOnly && !Number.isSafeInteger(spawnerPinned?.runId))
    throw new Error('Evidence-only spawner collection requires a completed pinned component');
  const selfDismountRecord = selfDismountGap && fs.existsSync('ci/self-dismount-gap-evidence.json')
    ? JSON.parse(fs.readFileSync('ci/self-dismount-gap-evidence.json', 'utf8')) : null;
  const selfDismountPinned = selfDismountGap && (evidenceOnly || capReleaseGap) ? selfDismountRecord : null;
  if (selfDismountGap && evidenceOnly && !Number.isSafeInteger(selfDismountPinned?.runId))
    throw new Error('Evidence-only self-dismount collection requires a completed pinned component');
  const capReleaseRecord = (capReleaseGap || capAudit) && fs.existsSync('ci/cap-release-gap-evidence.json')
    ? JSON.parse(fs.readFileSync('ci/cap-release-gap-evidence.json', 'utf8')) : null;
  const capReleasePinned = capReleaseGap && evidenceOnly ? capReleaseRecord : null;
  if (capReleaseGap && evidenceOnly && !Number.isSafeInteger(capReleasePinned?.runId))
    throw new Error('Evidence-only cap/release collection requires a completed pinned component');
  const runId = capReleaseGap ? (capReleasePinned ? capReleasePinned.runId : context.runId)
    : selfDismountGap ? (selfDismountPinned ? selfDismountPinned.runId : context.runId)
    : spawnerGap ? (spawnerPinned ? spawnerPinned.runId : context.runId)
    : rootDisconnectGap ? (rootDisconnectPinned ? rootDisconnectPinned.runId : context.runId)
    : hundredGap ? (hundredPinned ? hundredPinned.runId : context.runId)
    : handoffGap ? (handoffPinned ? handoffPinned.runId : context.runId)
    : branchGap ? (branchPinned ? branchPinned.runId : context.runId)
    : sizeGap ? (sizePinned ? sizePinned.runId : context.runId) : pinned ? pinned.runId : context.runId;
  const repo = context.repo;
  const legacyRuns = new Set(['46515225082', '46520685887', '46532127374', '46536118185']);
  const kindJobs = {
    evidence: 'verify', 'verified-jar': 'verify', 'visual-evidence': 'rendered_clients',
    'house-visual-evidence': 'rendered_houses', carryonTest: 'compatibility (carryonTest)',
    opacTest: 'compatibility (opacTest)', ftbTest: 'compatibility (ftbTest)',
    'size-visual-evidence': 'rendered_size', 'branch-visual-evidence': 'rendered_branch',
    'handoff-visual-evidence': 'rendered_handoff', 'hundred-visual-evidence': 'rendered_hundred',
    'root-disconnect-visual-evidence': 'rendered_root_disconnect', 'spawner-visual-evidence': 'rendered_spawner', 'self-dismount-visual-evidence': 'rendered_self_dismount', 'cap-release-visual-evidence': 'rendered_cap_release'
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
  const anchorPin = capReleaseGap ? capReleasePinned : selfDismountGap ? selfDismountPinned : spawnerGap ? spawnerPinned : rootDisconnectGap ? rootDisconnectPinned : hundredGap ? hundredPinned : handoffGap ? handoffPinned : branchGap ? branchPinned : sizeGap ? sizePinned : pinned;
  if (anchorPin && anchor.run.head_sha !== anchorPin.commit) throw new Error('Pinned verification commit mismatch');
  const protectedInputs = ['src/main', 'build.gradle.kts', 'gradle.properties',
    'settings.gradle', 'settings.gradle.kts', 'gradle', 'gradlew', 'gradlew.bat',
    'ci/target-baseline.json', 'ci/setup_java.py'];
  if (!sizeGap) protectedInputs.push('build.gradle');
  function unchangedInputs(commit) {
    cp.execFileSync('git', ['diff', '--exit-code', commit, 'HEAD', '--', ...protectedInputs], { stdio: 'pipe' });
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
  if (sizeGap) requiredKinds.push('size-visual-evidence');
  if (branchGap) requiredKinds.push('branch-visual-evidence');
  if (handoffGap) requiredKinds.push('handoff-visual-evidence');
  if (hundredGap) requiredKinds.push('hundred-visual-evidence');
  if (rootDisconnectGap) requiredKinds.push('root-disconnect-visual-evidence');
  if (spawnerGap) requiredKinds.push('spawner-visual-evidence');
  if (selfDismountGap) requiredKinds.push('self-dismount-visual-evidence');
  if (capReleaseGap) requiredKinds.push('cap-release-visual-evidence');
  let specifications;
  if (sizeGap) {
    if (!targetBaseline || !Array.isArray(pinned.components))
      throw new Error('Size-only collection requires the matched target and exact existing component pins');
    const expectedScope = {
      suite: 'size-only', actualFaeTested: false, controlledSizeOnly: true,
      faeProfileStatus: 'missing-effective-profile-and-unconfirmed-provider-hosting',
      carrierScale: 0.67, passengerScale: 1.0,
      scaleImplementation: 'minecraft:generic.scale base attribute; no Origins provider loaded'
    };
    if (sizeSource.schema !== 1 || sizeSource.source !== 'downloaded-original-actions-artifact'
        || Object.entries(expectedScope).some(([key, value]) => sizeSource.scope?.[key] !== value))
      throw new Error('Size-only source manifest must retain the controlled-size and missing-Fae boundary');
    unchangedInputs(sizeSource.commit);
    specifications = pinned.components.map(spec => ({ ...spec, requireSuccess: true }));
    specifications.push(sizePinned ? { ...sizePinned, kind: 'size-visual-evidence', requireSuccess: true }
      : { kind: 'size-visual-evidence', runId, commit: anchor.run.head_sha });
    if (branchGap) specifications.push(branchPinned ? { ...branchPinned, kind: 'branch-visual-evidence', requireSuccess: true }
      : { kind: 'branch-visual-evidence', runId, commit: anchor.run.head_sha });
    if (handoffGap) specifications.push(handoffPinned ? { ...handoffPinned, kind: 'handoff-visual-evidence', requireSuccess: true }
      : { kind: 'handoff-visual-evidence', runId, commit: anchor.run.head_sha });
    if (hundredGap) specifications.push(hundredPinned ? { ...hundredPinned, kind: 'hundred-visual-evidence', requireSuccess: true }
      : { kind: 'hundred-visual-evidence', runId, commit: anchor.run.head_sha });
    if (rootDisconnectGap) specifications.push(rootDisconnectPinned ? { ...rootDisconnectPinned, kind: 'root-disconnect-visual-evidence', requireSuccess: true }
      : { kind: 'root-disconnect-visual-evidence', runId, commit: anchor.run.head_sha });
    if (spawnerGap) specifications.push(spawnerPinned ? { ...spawnerPinned, kind: 'spawner-visual-evidence', requireSuccess: true }
      : { kind: 'spawner-visual-evidence', runId, commit: anchor.run.head_sha });
    if (selfDismountGap) specifications.push(selfDismountPinned ? { ...selfDismountPinned, kind: 'self-dismount-visual-evidence', requireSuccess: true }
      : { kind: 'self-dismount-visual-evidence', runId, commit: anchor.run.head_sha });
    if (capReleaseGap) specifications.push(capReleasePinned ? { ...capReleasePinned, kind: 'cap-release-visual-evidence', requireSuccess: true }
      : { kind: 'cap-release-visual-evidence', runId, commit: anchor.run.head_sha });
  } else if (pinned && Array.isArray(pinned.components)) {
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
  if (pinned?.components && specifications.filter(spec => evidenceOnly || !sizeGap
      || spec.kind !== (capReleaseGap ? 'cap-release-visual-evidence' : selfDismountGap ? 'self-dismount-visual-evidence' : spawnerGap ? 'spawner-visual-evidence' : rootDisconnectGap ? 'root-disconnect-visual-evidence' : hundredGap ? 'hundred-visual-evidence' : handoffGap ? 'handoff-visual-evidence' : branchGap ? 'branch-visual-evidence' : 'size-visual-evidence'))
      .some(spec => !Number.isSafeInteger(spec.artifactId) || !Number.isSafeInteger(spec.jobId)))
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
    if ((evidenceOnly || spec.requireSuccess) && !preserveFailure && job.conclusion !== 'success')
      throw new Error('Reused component job was not successful: ' + spec.kind);
    if (preserveFailure && (job.status !== 'completed' || job.conclusion === 'success'))
      throw new Error('Preserved failed attempt does not identify a completed non-success job');
    if (preserveFailure && spec.requireFailure && job.conclusion !== 'failure')
      throw new Error('Pinned size failed attempt must identify an actual failed job');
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
      if (spec.artifactId !== undefined || evidenceOnly || preserveFailure || job.conclusion === 'success')
        throw new Error('Missing required original artifact: ' + name);
      return null;
    }
    if (chosen.workflow_run && chosen.workflow_run.head_sha !== spec.commit)
      throw new Error('Artifact belongs to a different commit: ' + name);
    if (spec.startupFailure) {
      const startup = spec.startupFailure;
      const failed = job.steps?.find(step => step.name === startup.failedStep);
      const skipped = job.steps?.find(step => step.name === startup.skippedStep);
      if (!preserveFailure || spec.kind !== 'spawner-visual-evidence'
          || startup.phase !== 'original-jar-download'
          || startup.failedStep !== 'Download and verify the original delivered production JAR'
          || startup.skippedStep !== 'Non-op Survival spawner denial and matched native Creative control'
          || failed?.status !== 'completed' || failed?.conclusion !== 'failure'
          || skipped?.status !== 'completed' || skipped?.conclusion !== 'skipped'
          || failed.number >= skipped.number
          || chosen.size_in_bytes !== startup.archiveBytes
          || chosen.digest !== 'sha256:' + startup.archiveSHA256
          || !/^[0-9a-f]{64}$/.test(startup.archiveSHA256)
          || startup.members?.length !== 1
          || startup.members[0].file !== 'environment/java-runtime.json'
          || !Number.isSafeInteger(startup.members[0].bytes)
          || !/^[0-9a-f]{64}$/.test(startup.members[0].sha256))
        throw new Error('A report-free startup failure requires its exact artifact and observed pre-launch failed/skipped steps');
      const stepProof = step => ({ name: step.name, number: step.number,
        status: step.status, conclusion: step.conclusion });
      origin.startupFailure = { phase: startup.phase, reason: startup.reason, reportExpected: false,
        failedStep: stepProof(failed), skippedStep: stepProof(skipped), members: startup.members,
        archive: { id: chosen.id, bytes: chosen.size_in_bytes, sha256: startup.archiveSHA256 } };
    }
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
  const sizeFailedAttempts = sizePinned?.failedAttempts ?? [];
  const branchFailedAttempts = branchPinned?.failedAttempts ?? [];
  const handoffFailedAttempts = handoffPinned?.failedAttempts ?? [];
  const hundredFailedAttempts = hundredPinned?.failedAttempts ?? [];
  const rootDisconnectFailedAttempts = rootDisconnectRecord?.failedAttempts ?? [];
  const spawnerFailedAttempts = spawnerRecord?.failedAttempts ?? [];
  const selfDismountFailedAttempts = selfDismountRecord?.failedAttempts ?? [];
  const capReleaseFailedAttempts = capReleaseRecord?.failedAttempts ?? [];
  if (!Array.isArray(capReleaseFailedAttempts)) throw new Error("Pinned cap/release failedAttempts must be an array");
  if (!Array.isArray(selfDismountFailedAttempts)) throw new Error("Pinned self-dismount failedAttempts must be an array");
  if (!Array.isArray(spawnerFailedAttempts)) throw new Error('Pinned spawner failedAttempts must be an array');
  if (!Array.isArray(rootDisconnectFailedAttempts)) throw new Error('Pinned root-disconnect failedAttempts must be an array');
  if (!Array.isArray(hundredFailedAttempts)) throw new Error('Pinned rendered-100 failedAttempts must be an array');
  if (!Array.isArray(sizeFailedAttempts)) throw new Error('Pinned size failedAttempts must be an array');
  if (!Array.isArray(branchFailedAttempts)) throw new Error('Pinned branch failedAttempts must be an array');
  if (!Array.isArray(handoffFailedAttempts)) throw new Error('Pinned handoff failedAttempts must be an array');
  const failureSpecifications = [...(pinned?.preservedFailures || reuse?.preservedFailures || []),
    ...sizeFailedAttempts.map(spec => ({ ...spec, kind: 'size-visual-evidence', requireFailure: true })),
    ...branchFailedAttempts.map(spec => ({ ...spec, kind: 'branch-visual-evidence', requireFailure: true })),
    ...handoffFailedAttempts.map(spec => ({ ...spec, kind: 'handoff-visual-evidence', requireFailure: true })),
    ...hundredFailedAttempts.map(spec => ({ ...spec, kind: 'hundred-visual-evidence', requireFailure: true })),
    ...rootDisconnectFailedAttempts.map(spec => ({ ...spec, kind: 'root-disconnect-visual-evidence', requireFailure: true })),
    ...spawnerFailedAttempts.map(spec => ({ ...spec, kind: 'spawner-visual-evidence', requireFailure: true })),
    ...selfDismountFailedAttempts.map(spec => ({ ...spec, kind: 'self-dismount-visual-evidence', requireFailure: true })),
    ...capReleaseFailedAttempts.map(spec => ({ ...spec, kind: 'cap-release-visual-evidence', requireFailure: true }))];
  for (const spec of failureSpecifications) {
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
  if (sizeGap) {
    const original = selected.find(row => row.source.kind === 'verified-jar');
    if (!original || original.id !== sizeSource.artifactId || original.name !== sizeSource.artifactName
        || original.source.job.id !== sizeSource.jobId || String(sizeSource.runId) !== original.source.runId
        || sizeSource.commit !== original.source.commit
        || original.digest !== 'sha256:' + sizeSource.archive?.sha256
        || original.size_in_bytes !== sizeSource.archive?.bytes
        || ['file', 'bytes', 'sha256'].some(field => sizeSource.jar?.[field] !== expectedProductionJar[field]))
      throw new Error('Size-only input must be the exact original delivered archive and verified source artifact');
  }
  const outcome = kind => componentJobs.get(kind)?.job.conclusion || 'unknown';
  const compatibilityResults = Object.fromEntries(compatibilityProfiles.map(profile => [profile, outcome(profile)]));
  const compatibility = Object.values(compatibilityResults);
  const outcomes = {
    verify: outcome('evidence'), visual: outcome('visual-evidence'), houseVisual: outcome('house-visual-evidence'),
    compatibility: compatibility.every(value => value === 'success') ? 'success'
      : compatibility.includes('failure') ? 'failure' : 'incomplete'
  };
  if (sizeGap) outcomes.sizeVisual = outcome('size-visual-evidence');
  if (branchGap) outcomes.branchVisual = outcome('branch-visual-evidence');
  if (handoffGap) outcomes.handoffVisual = outcome('handoff-visual-evidence');
  if (hundredGap) outcomes.hundredVisual = outcome('hundred-visual-evidence');
  if (rootDisconnectGap) outcomes.rootDisconnectVisual = outcome('root-disconnect-visual-evidence');
  if (spawnerGap) outcomes.spawnerVisual = outcome('spawner-visual-evidence');
  if (selfDismountGap) outcomes.selfDismountVisual = outcome('self-dismount-visual-evidence');
  if (capReleaseGap) outcomes.capReleaseVisual = outcome('cap-release-visual-evidence');
  if (evidenceOnly && Object.values(outcomes).some(value => value !== 'success'))
    throw new Error('Evidence-only collection requires completed successful component jobs');
  const metadata = {
    sourceRunId: String(runId), sourceCommit: anchor.run.head_sha, sourceRunAttempt: anchor.run.run_attempt,
    sourceRunConclusion: anchor.run.conclusion, packagingOnly: evidenceOnly, targetedRecheck: opacRecheck, capAttemptAuditOnly: capAudit,
    jobs: outcomes, compatibilityProfiles: compatibilityResults, targetBaseline,
    runtimeProofRequired: targetBaseline !== null, expectedProductionJar,
    sizeGap: sizeGap ? { ...sizeSource.scope, originalArtifact: sizeSource,
      productionArchiveReused: true, fixtureBuildInputsDiffer: true,
      permittedFixtureBuildInputChanges: ['build.gradle'], protectedInputs,
      failedAttempts: preservedFailures.filter(row => row.source.kind === 'size-visual-evidence')
        .map(row => ({ artifactId: row.id, source: row.source, directory: row.directory })),
      component: componentJobs.get('size-visual-evidence') } : null,
    branchGap: branchGap ? { suite: 'branch-only', actualFaeTested: false, controlledSizeOnly: false,
      normalSizeBranchOnly: true, faeProfileStatus: 'missing-effective-profile-and-unconfirmed-provider-hosting',
      productionArchiveReused: true, component: componentJobs.get('branch-visual-evidence'),
      failedAttempts: preservedFailures.filter(row => row.source.kind === 'branch-visual-evidence')
        .map(row => ({ artifactId: row.id, source: row.source, directory: row.directory })) } : null,
    handoffGap: handoffGap ? { suite: 'handoff-only', actualFaeTested: false, controlledSizeOnly: false,
      normalSizeHandoffOnly: true, faeProfileStatus: 'missing-effective-profile-and-unconfirmed-provider-hosting',
      productionArchiveReused: true, component: componentJobs.get('handoff-visual-evidence'),
      failedAttempts: preservedFailures.filter(row => row.source.kind === 'handoff-visual-evidence')
        .map(row => ({ artifactId: row.id, source: row.source, directory: row.directory })) } : null,
    hundredGap: hundredGap ? { suite: 'hundred-only', actualFaeTested: false, controlledSizeOnly: false,
      rendered100Only: true, is100PlayerTest: false, faeProfileStatus: 'missing-effective-profile-and-unconfirmed-provider-hosting',
      productionArchiveReused: true, component: componentJobs.get('hundred-visual-evidence'),
      failedAttempts: preservedFailures.filter(row => row.source.kind === 'hundred-visual-evidence')
        .map(row => ({ artifactId: row.id, source: row.source, directory: row.directory })) } : null,
    rootDisconnectGap: rootDisconnectGap ? { suite: 'root-disconnect-only', actualFaeTested: false, controlledSizeOnly: false,
      normalSizeRootDisconnectOnly: true, faeProfileStatus: 'missing-effective-profile-and-unconfirmed-provider-hosting',
      productionArchiveReused: true, component: componentJobs.get('root-disconnect-visual-evidence'),
      failedAttempts: preservedFailures.filter(row => row.source.kind === 'root-disconnect-visual-evidence')
        .map(row => ({ artifactId: row.id, source: row.source, directory: row.directory })) } : null,
    spawnerGap: spawnerGap ? { suite: 'spawner-only', actualFaeTested: false, controlledSizeOnly: false,
      nonOpSpawnerOnly: true, faeProfileStatus: 'missing-effective-profile-and-unconfirmed-provider-hosting',
      productionArchiveReused: true, component: componentJobs.get('spawner-visual-evidence'),
      failedAttempts: preservedFailures.filter(row => row.source.kind === 'spawner-visual-evidence')
        .map(row => ({ artifactId: row.id, source: row.source, directory: row.directory })) } : null,
    selfDismountGap: selfDismountGap ? { suite: 'self-dismount-only', actualFaeTested: false, controlledSizeOnly: false,
      normalSizeSelfDismountOnly: true, faeProfileStatus: 'missing-effective-profile-and-unconfirmed-provider-hosting',
      productionArchiveReused: true, component: componentJobs.get('self-dismount-visual-evidence'),
      failedAttempts: preservedFailures.filter(row => row.source.kind === 'self-dismount-visual-evidence')
        .map(row => ({ artifactId: row.id, source: row.source, directory: row.directory })) } : null,
    capReleaseGap: capReleaseGap ? { suite: 'cap-release-only', actualFaeTested: false, controlledSizeOnly: false,
      nativeCapReleaseOnly: true, is100PlayerTest: false, faeProfileStatus: 'missing-effective-profile-and-unconfirmed-provider-hosting',
      productionArchiveReused: true, component: componentJobs.get('cap-release-visual-evidence'),
      failedAttempts: preservedFailures.filter(row => row.source.kind === 'cap-release-visual-evidence')
        .map(row => ({ artifactId: row.id, source: row.source, directory: row.directory })) } : null,
    productionSource: componentJobs.get('verified-jar'),
    targetBaselineSource: targetBaseline ? { file: 'ci/target-baseline.json', commit: anchor.run.head_sha } : null,
    preservedFailedStartupArtifact: pinned ? pinned.preservedFailedStartupArtifact || null : null,
    preservedFailures,
    sourceJobDetails: [...new Map([...componentJobs.values(), ...preservedFailures.map(row => row.source)]
      .map(origin => [origin.runId + ':' + origin.job.id, origin])).values()],
    selectedArtifacts: selected, supersededArtifacts: superseded,
    selectionRule: capReleaseGap ? 'Thirteen exact existing components plus only native cap denial and full release using the existing two clients/100 pigs and cap 100; original production archive and wide branching frame reused'
      : selfDismountGap ? 'Twelve exact existing components plus only ordinary normal-size native self-dismount followed by walking and stop; original production archive reused, no Fae or controlled size substitution'
      : spawnerGap ? 'Eleven exact existing components plus one native non-op Survival spawner denial and matched Creative control; original production archive reused, previous protected and house cases not replayed'
      : rootDisconnectGap ? 'Ten exact existing components plus one native root-carrier disconnect/reconnect with a continuously connected passenger; original production archive reused, no completed gameplay suite repeated'
      : hundredGap ? 'Nine exact existing components plus one rendered 100-pig frame with two native clients; original production archive reused, no headless profile or completed small-tree suite repeated'
      : handoffGap ? 'Eight exact existing components plus only the native seated mob handoff component; original production archive reused, no completed gameplay suite repeated'
      : branchGap ? 'Seven exact existing components, including the completed scale result, plus only the normal-size branch/reconnect component; original production archive reused'
      : sizeGap ? 'Six exact existing components plus only the controlled-size native component; production archive reused, fixture build wiring differs'
      : pinned?.components ? 'Exact original component artifact/job IDs, retaining each source run and commit'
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
