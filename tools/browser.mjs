// The browser of the scripts of tools/: the library `playwright-core`, which `npm ci --prefix tools` installs at the
// version and the checksum of tools/package-lock.json (or `playwright` where Node finds it, NODE_PATH included), and
// the browser that CHROME_PATH names, else the Chrome of the machine, else the one that the library installed.
import { createRequire } from "node:module";

function library(script) {
  const require = createRequire(import.meta.url);
  for (const name of ["playwright-core", "playwright"]) {
    try {
      return require(name).chromium;
    } catch (error) {
      if (error.code !== "MODULE_NOT_FOUND") throw error;
    }
  }
  console.error(`${script}: playwright-core is not installed (npm ci --prefix tools)`);
  process.exit(2);
}

/** Starts the browser, or says as [script] why it cannot and exits with status 2. */
export async function launch(script) {
  const chromium = library(script);
  const args = ["--no-proxy-server"]; // the application is on this machine
  const ways = process.env.CHROME_PATH ? [{ executablePath: process.env.CHROME_PATH }] : [{ channel: "chrome" }, {}];
  let last;
  for (const way of ways) {
    try {
      return await chromium.launch({ args, ...way });
    } catch (error) {
      last = error;
    }
  }
  console.error(`${script}: no browser to start: ${last.message.split("\n")[0]}`);
  process.exit(2);
}
