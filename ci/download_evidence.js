// Read exact artifact IDs through REST. The download-artifact action can omit a
// retry when its internal name deduplication chooses a different artifact ID.
module.exports = async ({ github, context, core }) => {
  const fs = require('fs');
  const path = require('path');
  const crypto = require('crypto');
  const cp = require('child_process');
  if (process.env.GITHUB_ACTIONS !== 'true') throw new Error('Hosted evidence collection only');
  const root = 'build/evidence-batch';
  const sourcePath = path.join(root, 'SOURCE.json');
  const source = JSON.parse(fs.readFileSync(sourcePath, 'utf8'));
  const wanted = source.selectedArtifacts.map(a => ({ ...a, directory: 'current/' + a.name }));
  for (const failed of source.preservedFailures || []) {
    if (!/^prior\/failed-[a-zA-Z0-9-]+-\d+-\d+$/.test(failed.directory))
      throw new Error('Invalid preserved-failure directory');
    wanted.push(failed);
  }
  if (source.preservedFailedStartupArtifact) {
    const failed = source.supersededArtifacts.find(a => a.id === source.preservedFailedStartupArtifact);
    if (!failed) throw new Error('Missing metadata for the original failed startup artifact');
    wanted.push({ ...failed, directory: 'prior/startup-' + source.sourceRunId });
  }
  fs.mkdirSync('build/evidence-downloads', { recursive: true });
  if (new Set(wanted.map(a => a.id)).size !== wanted.length
      || new Set(wanted.map(a => a.directory)).size !== wanted.length)
    throw new Error('Duplicate artifact ID or extraction directory');
  const receipts = [];
  for (const artifact of wanted) {
    if (!Number.isSafeInteger(artifact.id) || !/^[a-zA-Z0-9-]+$/.test(artifact.name)
        || !/^sha256:[0-9a-f]{64}$/.test(artifact.digest))
      throw new Error('Invalid pinned artifact identity');
    const response = await github.rest.actions.downloadArtifact({
      ...context.repo, artifact_id: artifact.id, archive_format: 'zip'
    });
    const bytes = Buffer.from(response.data);
    const sha256 = crypto.createHash('sha256').update(bytes).digest('hex');
    if ('sha256:' + sha256 !== artifact.digest)
      throw new Error('Downloaded artifact does not match original SHA-256: ' + artifact.id);
    if (artifact.size_in_bytes && bytes.length !== artifact.size_in_bytes)
      throw new Error('Downloaded artifact does not match original size: ' + artifact.id);
    const archive = path.join('build/evidence-downloads', artifact.id + '.zip');
    fs.writeFileSync(archive, bytes);
    // Validate member paths and file types before extracting any original bytes.
    cp.execFileSync('python3', ['-c', `
import pathlib, stat, sys, zipfile
archive, destination = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
with zipfile.ZipFile(archive) as z:
    if z.testzip() is not None:
        raise SystemExit('Artifact ZIP failed its CRC check')
    for member in z.infolist():
        p = pathlib.PurePosixPath(member.filename)
        mode = member.external_attr >> 16
        if p.is_absolute() or '..' in p.parts or '\\\\' in member.filename or stat.S_ISLNK(mode):
            raise SystemExit('Unsafe artifact member path or symlink')
    destination.mkdir(parents=True, exist_ok=False)
    z.extractall(destination)
`, archive, path.join(root, artifact.directory)], { stdio: 'pipe' });
    receipts.push({ id: artifact.id, name: artifact.name, directory: artifact.directory,
      sha256, bytes: bytes.length, source: artifact.source });
    core.info('Preserved exact artifact ' + artifact.id + ' (' + bytes.length + ' bytes, SHA-256 ' + sha256 + ')');
  }
  source.downloadedArtifacts = receipts;
  fs.writeFileSync(sourcePath, JSON.stringify(source, null, 2) + '\n');
  core.info('Collected all ' + receipts.length + ' requested original artifacts');
};
