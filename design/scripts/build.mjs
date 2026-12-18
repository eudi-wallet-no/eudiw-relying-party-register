import { copyFile, mkdir } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

const designDirectory = path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const packageDirectory = path.join(designDirectory, "node_modules/@digdir/designsystemet-css");

const applications = ["eudiw-rp-register-admin", "eudiw-rp-register-lookup-web"];

const sharedStyleFiles = [
    { packagePath: "dist/src/index.css", fileName: "components.css" },
    { packagePath: "LICENSE", fileName: "LICENSE" }
];

function getSharedStylesDirectory(application) {
    return path.join(
        designDirectory,
        "..",
        "apps",
        application,
        "src/main/resources/static/designsystemet"
    );
}

async function copySharedStyleFiles(application) {
    const destination = getSharedStylesDirectory(application);

    await mkdir(destination, { recursive: true });
    for (const styleFile of sharedStyleFiles) {
        await copyFile(
            path.join(packageDirectory, styleFile.packagePath),
            path.join(destination, styleFile.fileName)
        );
    }
}

for (const application of applications) {
    await copySharedStyleFiles(application);
}
