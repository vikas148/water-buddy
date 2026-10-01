import { INestApplication, ValidationPipe } from '@nestjs/common';
import { installServerLogs } from './common/server-logs/request-logging';

/** Shared by main.ts and the e2e tests so both run with the same request handling. */
export function configureApp(app: INestApplication) {
  app.useGlobalPipes(new ValidationPipe({ whitelist: true, transform: true }));
  // The admin panel runs on its own origin (admin.<domain>, localhost:3001 in development).
  app.enableCors({
    origin: (process.env.ADMIN_ORIGINS ?? 'http://localhost:3001').split(',').map((o) => o.trim()),
    allowedHeaders: ['Authorization', 'Content-Type', 'If-None-Match'],
    exposedHeaders: ['ETag'],
  });
  app.enableShutdownHooks();
  installServerLogs(app);
  return app;
}
