# Development & Build Guide

This guide explains how to compile the Moneydance MCP server plugin from source and set up your local development environment.

## Prerequisites

1.  **Java Development Kit (JDK) 17+**
2.  **Moneydance DevKit**
    - Download the devkit from [The Infinite Kind Developer Site](https://infinitekind.com/developer).
    - Extract the `.tar.gz` archive.
    - Copy `extadmin.jar` and `moneydance-dev.jar` from the extracted `lib/` directory into this project's `plugin/lib/` directory. The build also accepts them still inside `plugin/lib/moneydance-devkit-5.1/lib/`.
    - The plugin uses API added after the public 5.1 devkit (`NetWorthCalculator`, `Account.getIncludeInNetWorth()`), so an older devkit will not compile. If your copy is out of date, point the build at another directory with `-Pdevkit_dir=<dir>` (or the `MD_DEVKIT_DIR` environment variable) — the JARs shipped inside an installed Moneydance carry the current API.

## Build Process

The project uses a standard Gradle wrapper to compile the Java source code and package it into a Moneydance Extension (`.mxt`) file.

### macOS and Linux

From the repository root:

```bash
./sign.sh                  # build and sign, prompting for the key passphrase
./sign.sh --generate-key   # create a signing key first, if you don't have one
./sign.sh --no-clean       # skip the clean, for a quicker rebuild
```

The script finds a usable devkit, generates a key if you ask it to, pipes the passphrase to the signing tool so
it never appears in your shell history or in `ps`, and checks that the finished `.mxt` really is signed. If
signing fails it deletes the unsigned archive rather than leaving one in `dist/` for something else to pick up.

`MD_KEY_PASSPHRASE` and `MD_DEVKIT_DIR` are honoured if you'd rather not be prompted.

To run Gradle directly instead: `cd plugin && ./gradlew test`.

### Windows

1.  Open a terminal in the `plugin/` directory.
2.  Run the build task:
    ```bash
    .\gradlew.bat signExt
    ```
3.  During the build process, you will be prompted to enter a **passphrase**.
    - This unlocks the private key used to sign the extension.
    - For local development, enter the default passphrase: `devkey123`.

If the build is successful, the signed extension file will be generated at:
`plugin/dist/mcpserver.mxt`

### Signing keys

`plugin/priv_key` and `plugin/pub_key` are generated per machine and are not in git. The key is your publisher
identity: sign with a different one and Moneydance treats the extension as coming from someone else, so users
see the unknown-signature warning again. If you already release from another machine, copy that key pair across
rather than generating a new one.

## Installation for Developers

If you have built the `.mxt` yourself, follow the same installation steps as an end-user, but select your locally built file.

👉 **[See User Installation Guide](user-guide.md)**

## Testing

We use JUnit 5 for unit testing. Logic is isolated into plain Java classes to allow testing without the Moneydance JVM.

```bash
cd plugin
./gradlew test          # macOS and Linux
.\gradlew.bat test      # Windows
```

If the tests fail to compile against the devkit in `plugin/lib/`, point the build at a current one:
`./gradlew test -Pdevkit_dir=/Applications/Moneydance.app/Contents/Java`.

## Protocol Implementation Notes

- **HTTP Endpoint**: The Java plugin listens on `127.0.0.1:38867`.
- **JSON Format**: We use a custom, zero-dependency JSON builder and parser to avoid classloader conflicts.
- **MCP Version**: Target version `2024-11-05`.
