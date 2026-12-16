import * as esbuild from "esbuild";
import { polyfillNode } from "esbuild-plugin-polyfill-node";
await esbuild.build({
  entryPoints: ["gramjs-entry.js"],
  bundle: true,
  minify: true,
  platform: "browser",
  format: "iife",
  outfile: "www/gramjs.js",
  banner: { js: "/* GramJS (telegram npm) browser bundle with node polyfills, MIT. */" },
  plugins: [polyfillNode()],
  define: { "process.env.NODE_ENV": '"production"', global: "window" },
  logLevel: "info",
});
