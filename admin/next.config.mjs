/** @type {import('next').NextConfig} */
const nextConfig = {
  // A self-contained server in .next/standalone, for the Docker image (Cloud Run).
  output: 'standalone',
};
export default nextConfig;
