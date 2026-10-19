import { INestApplication, ValidationPipe } from '@nestjs/common';
import { installServerLogs } from './common/server-logs/request-logging';

/** Shared by main.ts and the e2e tests so both run with the same request handling. */
export function configureApp(app: INestApplication) {
  app.useGlobalPipes(new ValidationPipe({ whitelist: true, transform: true }));
  // The admin panel runs on its own origin (admin.<domain>, localhost:3001 in development).
  app.enableCors({
    // Separated by commas or spaces (Cloud Run gives each service two addresses).
    origin: (process.env.ADMIN_ORIGINS ?? 'http://localhost:3001').split(/[\s,]+/).filter(Boolean),
    allowedHeaders: ['Authorization', 'Content-Type', 'If-None-Match'],
    exposedHeaders: ['ETag'],
  });
  app.enableShutdownHooks();
  // Don't name the server software, and lock down the few HTML pages (invite, privacy): inline
  // styles only, no scripts, never inside another site's frame.
  app.getHttpAdapter().getInstance().disable('x-powered-by');
  app.use((_req: unknown, res: { setHeader: (k: string, v: string) => void }, next: () => void) => {
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('X-Frame-Options', 'DENY');
    res.setHeader('Referrer-Policy', 'no-referrer');
    res.setHeader('Strict-Transport-Security', 'max-age=31536000; includeSubDomains');
    res.setHeader('Content-Security-Policy', "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
    next();
  });
  installServerLogs(app);
  return app;
}
