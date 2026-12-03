// Hosted fixture input: reuse the exact player JAR already delivered to Anya.
// This step never builds a replacement or uploads third-party runtime assets.
module.exports = async ({ github, context, core }) => {
  const fs = require('fs');
  const path = require('path');
  const crypto = require('crypto');
  const cp = require('child_process');
  if (process.env.GITHUB_ACTIONS !== 'true') throw new Error('Hosted original-JAR download only');
  const pin = JSON.parse(fs.readFileSync('ci/size-gap-source.json', 'utf8'));
  if (pin.schema !== 1 || pin.repository !== 'WeepingAngeIs/zCarrryeverything'
      || context.repo.owner + '/' + context.repo.repo !== pin.repository
      || !Number.isSafeInteger(pin.runId) || !Number.isSafeInteger(pin.artifactId)
      || !Number.isSafeInteger(pin.jobId) || !/^[0-9a-f]{40}$/.test(pin.commit)
      || !/^carryeverything-[A-Za-z0-9_.-]+\.jar$/.test(pin.jar.file)
      || !/^[0-9a-f]{64}$/.test(pin.jar.sha256) || !/^[0-9a-f]{64}$/.test(pin.archive.sha256)
      || !Number.isSafeInteger(pin.jar.bytes) || !Number.isSafeInteger(pin.archive.bytes))
    throw new Error('Invalid original production artifact pin');
  const [{ data: run }, artifacts, jobs] = await Promise.all([
    github.rest.actions.getWorkflowRun({ ...context.repo, run_id: pin.runId }),
    github.paginate(github.rest.actions.listWorkflowRunArtifacts, {
      ...context.repo, run_id: pin.runId, per_page: 100
    }),
    github.paginate(github.rest.actions.listJobsForWorkflowRun, {
      ...context.repo, run_id: pin.runId, filter: 'latest', per_page: 100
    })
  ]);
  const job = jobs.find(item => item.id === pin.jobId);
  if (run.head_sha !== pin.commit || run.head_branch !== 'work/carry-everything-1.21.1'
      || !job || job.run_id !== pin.runId || job.name !== 'verify' || job.conclusion !== 'success')
    throw new Error('Original JAR did not come from the pinned successful production job');
  const artifact = artifacts.find(item => item.id === pin.artifactId);
  if (!artifact || artifact.expired || artifact.name !== pin.artifactName
      || artifact.size_in_bytes !== pin.archive.bytes || artifact.digest !== 'sha256:' + pin.archive.sha256
      || artifact.workflow_run?.head_sha !== pin.commit)
    throw new Error('Original artifact metadata no longer matches the inspected pin');
  // Storage can return a transient ServerBusy after the metadata checks pass.
  // Retry only the same read; identity checks below still apply to every byte.
  let response;
  for (let attempt = 1; attempt <= 3; attempt++) {
    try {
      response = await github.rest.actions.downloadArtifact({
        ...context.repo, artifact_id: pin.artifactId, archive_format: 'zip'
      });
      break;
    } catch (error) {
      if (attempt === 3 || ![429, 500, 502, 503, 504].includes(error.status)) throw error;
      core.warning('Original artifact storage returned HTTP ' + error.status
        + '; retrying the same pinned artifact (' + attempt + '/3).');
      await new Promise(resolve => setTimeout(resolve, attempt * 2000));
    }
  }
  const bytes = Buffer.from(response.data);
  if (bytes.length !== pin.archive.bytes || crypto.createHash('sha256').update(bytes).digest('hex') !== pin.archive.sha256)
    throw new Error('Original artifact download failed its exact byte identity check');
  const temporary = path.join(process.env.RUNNER_TEMP, 'carry-original-artifact-' + pin.artifactId + '.zip');
  fs.writeFileSync(temporary, bytes);
  const destination = path.resolve('build/libs', pin.jar.file);
  // Inspect the ZIP and extract only the requested own-production JAR. Never
  // extract worlds, test modules, dependencies, or arbitrary archive paths.
  cp.execFileSync('python3', ['-c', `
import hashlib, pathlib, stat, sys, zipfile
archive, destination = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
filename, expected_size, expected_hash = sys.argv[3], int(sys.argv[4]), sys.argv[5]
with zipfile.ZipFile(archive) as z:
    if z.testzip() is not None:
        raise SystemExit('Original archive CRC check failed')
    for member in z.infolist():
        p = pathlib.PurePosixPath(member.filename)
        if p.is_absolute() or '..' in p.parts or '\\\\' in member.filename or stat.S_ISLNK(member.external_attr >> 16):
            raise SystemExit('Unsafe original artifact member')
    matches = [m for m in z.infolist() if m.filename == 'libs/' + filename]
    if len(matches) != 1:
        raise SystemExit('Expected one exact original player JAR')
    data = z.read(matches[0])
    if len(data) != expected_size or hashlib.sha256(data).hexdigest() != expected_hash:
        raise SystemExit('Original player JAR differs from the delivered binary')
destination.parent.mkdir(parents=True, exist_ok=True)
if any(destination.parent.iterdir()):
    raise SystemExit('Original-JAR destination must be empty before extraction')
destination.write_bytes(data)
`, temporary, destination, pin.jar.file, String(pin.jar.bytes), pin.jar.sha256], { stdio: 'pipe' });
  const receipt = Object.fromEntries(['schema', 'repository', 'runId', 'commit', 'artifactId', 'archive', 'source']
    .map(key => [key, pin[key]]));
  receipt.jar = { ...pin.jar, path: destination };
  const receiptPath = path.resolve('build/original-jar-receipt.json');
  fs.writeFileSync(receiptPath, JSON.stringify(receipt, null, 2) + '\n');
  core.exportVariable('CARRY_PACKAGED_JAR', destination);
  core.exportVariable('CARRY_ORIGINAL_JAR_RECEIPT', receiptPath);
  core.info('Reusing production JAR from run ' + pin.runId + ', commit ' + pin.commit
    + ', ' + pin.jar.bytes + ' bytes, SHA-256 ' + pin.jar.sha256);
};
