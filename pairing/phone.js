import { gcm } from "@noble/ciphers/aes.js";

const element = id => document.getElementById(id);
const send = element("send");
const input = element("token");
const error = element("error");
const keyText = location.hash.slice(1);
history.replaceState(null, "", "/");
if (!/^[a-f0-9]{64}$/.test(keyText)) {
  send.disabled = input.disabled = true;
  error.textContent = "Scan the current QR code on your TV to start again.";
}
send.onclick = async () => {
  if (send.disabled) return;
  const token = input.value.trim().replace(/^Bearer\s+/i, "").trim();
  if (!/^[a-zA-Z0-9._~+/=-]{20,4096}$/.test(token) || /^[a-f0-9]{32}$/i.test(token)) {
    error.textContent = "Copy the long API Read Access Token, not the short API key.";
    return;
  }
  send.disabled = true;
  send.textContent = "Sending…";
  error.textContent = "";
  const timer = new AbortController();
  const timeout = setTimeout(() => timer.abort(), 12000);
  try {
    const key = Uint8Array.from(keyText.match(/../g), hex => parseInt(hex,16));
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const code = String(crypto.getRandomValues(new Uint32Array(1))[0] % 1000000).padStart(6,"0");
    const plain = new TextEncoder().encode(code + ":" + token);
    const sealed = gcm(key, iv).encrypt(plain);
    plain.fill(0);
    key.fill(0);
    const packet = new Uint8Array(iv.length + sealed.length);
    packet.set(iv);
    packet.set(sealed,iv.length);
    const response = await fetch("/pair", {
      method:"POST", headers:{"Content-Type":"application/octet-stream"},
      body:packet, credentials:"omit", redirect:"error", signal:timer.signal
    });
    if (response.status !== 202) throw new Error();
    input.value = "";
    element("entry").hidden = true;
    element("code").textContent = code.slice(0,3) + " " + code.slice(3);
    element("sent").hidden = false;
  } catch {
    error.textContent = "Check your TV. If no code appears, check Wi-Fi and scan a fresh QR code.";
    send.disabled = false;
    send.textContent = "Try again";
  } finally { clearTimeout(timeout); }
};
input.addEventListener("keydown", event => { if (event.key === "Enter") send.click(); });
