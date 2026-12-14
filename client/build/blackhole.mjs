import net from "node:net";
net
  .createServer((socket) => {
    // Accept and never respond: simulates a stalled update server.
    socket.on("error", () => {});
  })
  .listen(8791, "127.0.0.1", () => console.log("blackhole listening on 8791"));
