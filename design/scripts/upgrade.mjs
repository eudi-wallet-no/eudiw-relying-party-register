import { execFileSync } from "node:child_process";
import path from "node:path";
import { fileURLToPath } from "node:url";

const scriptPath = fileURLToPath(import.meta.url);
const designDirectory = path.dirname(path.dirname(scriptPath));
const packages = ["@digdir/designsystemet", "@digdir/designsystemet-css"];

export function upgradeDesignsystemet(runNpm = executeNpm) {
    const versions = packages.map(packageName =>
        runNpm(["view", packageName, "dist-tags.latest"]).trim()
    );
    const version = versions[0];

    const hasSharedStableVersion = versions.every(candidate => candidate === version)
        && /^\d+\.\d+\.\d+$/.test(version);

    if (!hasSharedStableVersion) {
        throw new Error("The latest versions must be the same stable version. No packages were changed.");
    }

    runNpm([
        "install",
        "--save-dev",
        "--save-exact",
        ...packages.map(packageName => `${packageName}@${version}`)
    ]);
    runNpm(["run", "build"]);

    return version;
}

function executeNpm(args) {
    return execFileSync("npm", args, {
        cwd: designDirectory,
        encoding: "utf8",
        stdio: args[0] === "view" ? ["ignore", "pipe", "inherit"] : "inherit"
    });
}

if (process.argv[1] && path.resolve(process.argv[1]) === scriptPath) {
    try {
        const version = upgradeDesignsystemet();

        console.log(`Designsystemet ${version} is installed. Examine the output before commit and push.`);
    } catch (error) {
        console.error(error.message);
        process.exitCode = 1;
    }
}
