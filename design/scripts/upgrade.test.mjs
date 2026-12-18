import assert from "node:assert/strict";
import test from "node:test";
import { upgradeDesignsystemet } from "./upgrade.mjs";

test("Should install the same exact latest version and rebuild the output", () => {
    const commands = [];
    const runNpm = args => {
        commands.push(args);

        return args[0] === "view" ? "1.25.0\n" : undefined;
    };

    const version = upgradeDesignsystemet(runNpm);

    assert.equal(version, "1.25.0");
    assert.deepEqual(commands, [
        ["view", "@digdir/designsystemet", "dist-tags.latest"],
        ["view", "@digdir/designsystemet-css", "dist-tags.latest"],
        [
            "install",
            "--save-dev",
            "--save-exact",
            "@digdir/designsystemet@1.25.0",
            "@digdir/designsystemet-css@1.25.0"
        ],
        ["run", "build"]
    ]);
});

test("Should leave packages unchanged when the latest versions differ", () => {
    const commands = [];
    const runNpm = args => {
        commands.push(args);

        return args[1] === "@digdir/designsystemet" ? "1.25.0" : "1.24.1";
    };

    assert.throws(() => upgradeDesignsystemet(runNpm), /same stable version/);
    assert.equal(commands.length, 2);
    assert.ok(commands.every(args => args[0] === "view"));
});

test("Should leave packages unchanged when the latest tag is a prerelease", () => {
    const commands = [];
    const runNpm = args => {
        commands.push(args);

        return "1.25.0-beta.1";
    };

    assert.throws(() => upgradeDesignsystemet(runNpm), /same stable version/);
    assert.ok(commands.every(args => args[0] === "view"));
});

test("Should stop before installation when a registry query fails", () => {
    const commands = [];
    const runNpm = args => {
        commands.push(args);
        throw new Error("Registry unavailable");
    };

    assert.throws(() => upgradeDesignsystemet(runNpm), /Registry unavailable/);
    assert.deepEqual(commands, [["view", "@digdir/designsystemet", "dist-tags.latest"]]);
});

test("Should not build when package installation fails", () => {
    const commands = [];
    const runNpm = args => {
        commands.push(args);

        if (args[0] === "install") {
            throw new Error("Installation failed");
        }

        return "1.25.0";
    };

    assert.throws(() => upgradeDesignsystemet(runNpm), /Installation failed/);
    assert.ok(!commands.some(args => args[0] === "run"));
});

test("Should report a failed build instead of returning an upgraded version", () => {
    const runNpm = args => {
        if (args[0] === "run") {
            throw new Error("Build failed");
        }

        return args[0] === "view" ? "1.25.0" : undefined;
    };

    assert.throws(() => upgradeDesignsystemet(runNpm), /Build failed/);
});
