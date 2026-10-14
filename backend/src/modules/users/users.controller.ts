import { Body, Controller, Delete, Get, Patch, UseGuards } from '@nestjs/common';
import { IsIn, IsInt, IsNumber, IsOptional, IsString, Matches, Max, MaxLength, Min, ValidateIf } from 'class-validator';
import { CurrentUser } from '../../common/decorators/current-user.decorator';
import { AuthUser, FirebaseAuthGuard } from '../../common/guards/firebase-auth.guard';
import { UsersService } from './users.service';

const TIME = /^([01]\d|2[0-3]):[0-5]\d$/;

/** Every field is optional; null clears the ones that can be empty. */
export class UpdateMeDto {
  @IsOptional()
  @ValidateIf((_, v) => v !== null)
  @IsString()
  @MaxLength(40)
  name?: string | null;

  @IsOptional()
  @IsString()
  @MaxLength(64)
  tz?: string;

  @IsOptional()
  @ValidateIf((_, v) => v !== null)
  @IsInt()
  @Min(500)
  @Max(8000)
  goalMl?: number | null;

  @IsOptional()
  @Matches(TIME)
  wakeTime?: string;

  @IsOptional()
  @Matches(TIME)
  sleepTime?: string;

  @IsOptional()
  @ValidateIf((_, v) => v !== null)
  @IsNumber()
  @Min(20)
  @Max(300)
  weightKg?: number | null;

  @IsOptional()
  @IsIn(['LOW', 'MODERATE', 'HIGH'])
  activity?: string;

  @IsOptional()
  @IsIn(['ALWAYS_PEEK', 'REMINDER_ONLY', 'OFF'])
  overlayMode?: string;

  // Onboarding survey: what the daily goal is worked out from. Null clears.
  @IsOptional()
  @ValidateIf((_, v) => v !== null)
  @IsIn(['FEMALE', 'MALE', 'OTHER'])
  sex?: string | null;

  @IsOptional()
  @ValidateIf((_, v) => v !== null)
  @IsInt()
  @Min(1900)
  @Max(2100)
  birthYear?: number | null;

  @IsOptional()
  @ValidateIf((_, v) => v !== null)
  @IsNumber()
  @Min(80)
  @Max(250)
  heightCm?: number | null;

  /** Minutes of exercise in a usual week. */
  @IsOptional()
  @ValidateIf((_, v) => v !== null)
  @IsInt()
  @Min(0)
  @Max(3000)
  exerciseMinWeek?: number | null;

  @IsOptional()
  @ValidateIf((_, v) => v !== null)
  @IsIn(['COOL', 'TEMPERATE', 'HOT', 'VERY_HOT'])
  climate?: string | null;

  /** Where the person lives, picked in the app (ISO 3166 code, e.g. "IN"). The phone's guesses never change it after this. Can't be cleared. */
  @ValidateIf((_, v) => v !== undefined)
  @Matches(/^[A-Z]{2}$/)
  country?: string;
}

@UseGuards(FirebaseAuthGuard)
@Controller('v1/me')
export class UsersController {
  constructor(private readonly service: UsersService) {}

  @Get()
  getMe(@CurrentUser() user: AuthUser) {
    return this.service.getMe(user.id);
  }

  @Patch()
  updateMe(@CurrentUser() user: AuthUser, @Body() body: UpdateMeDto) {
    return this.service.updateMe(user.id, body);
  }

  /** Account and data deletion, required by Google Play. */
  @Delete()
  deleteMe(@CurrentUser() user: AuthUser) {
    return this.service.deleteAccount(user.id);
  }
}
