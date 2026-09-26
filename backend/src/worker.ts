import { NestFactory } from '@nestjs/core';
import { WorkerModule } from './workers/worker.module';

// Separate entrypoint so workers scale independently of the API on Cloud Run.
async function bootstrap() {
  const app = await NestFactory.createApplicationContext(WorkerModule);
  app.enableShutdownHooks();
}
bootstrap();
