export default {
  server: {
    proxy: { "/api": process.env.API_TARGET || "http://localhost:8080" },
  },
};
