/* GramJS browser bundle entry (built to www/gramjs.js with esbuild + node polyfills). */
import { TelegramClient, Api } from "telegram";
import { StringSession } from "telegram/sessions";
import { CustomFile } from "telegram/client/uploads";
import { Buffer } from "buffer";

if (typeof window !== "undefined" && !window.Buffer) window.Buffer = Buffer;
window.GramJS = { TelegramClient, Api, StringSession, CustomFile, Buffer };
