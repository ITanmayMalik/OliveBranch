// Stops a Functions deploy that would break staff and admin sign-in without any sign of it.
const fs = require("node:fs");
const path = require("node:path");

// The CLI also reads .env.<alias> when .firebaserc gives this project another name.
function aliases(directory, project) {
  try {
    const {projects = {}} = JSON.parse(fs.readFileSync(path.join(directory, "..", ".firebaserc"), "utf8"));
    return Object.keys(projects).filter((alias) => projects[alias] === project);
  } catch {
    return [];
  }
}

// Reads the same files the Firebase CLI does. A later file wins.
function missingSettings(directory, project) {
  const values = {};
  const named = project ? [project, ...aliases(directory, project)] : [];
  for (const name of [".env", ...named.map((suffix) => `.env.${suffix}`)]) {
    const file = path.join(directory, name);
    if (!fs.existsSync(file)) continue;
    for (const line of fs.readFileSync(file, "utf8").split(/\r?\n/)) {
      const match = /^\s*(?:export\s+)?([A-Z0-9_]+)\s*=\s*(.*?)\s*$/.exec(line);
      if (match) values[match[1]] = match[2].replace(/^(["'])(.*)\1$/, "$2");
    }
  }
  return ["ORG_SIGN_IN_API_KEY"].filter((key) => !values[key]);
}

if (require.main === module) {
  const missing = missingSettings(path.resolve(__dirname, ".."), process.env.GCLOUD_PROJECT);
  if (missing.length) {
    console.error(`Deploy stopped. Set ${missing.join(", ")} in functions/.env.<project> (see functions/.env.example).`);
    process.exit(1);
  }
}

module.exports = {missingSettings};
