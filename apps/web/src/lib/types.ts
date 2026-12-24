import type {
  ArtworkUploadJobStatus,
  CreditRole,
  MovieSortField,
  PersonDiscipline,
  Role,
  SortDirection,
} from '$lib/api/generated/graphql';

export type { CreditRole, MovieSortField, PersonDiscipline, SortDirection };

export interface AuthUser {
  id: string;
  email: string;
  displayName: string;
  role: Role;
  createdAt: string;
}

export interface AuthPayload {
  accessToken: string;
  expiresInSeconds: number;
  user: AuthUser;
}

export interface Artwork {
  id: string;
  originalUrl: string;
  thumbnailUrl: string;
  contentType: string;
  width: number;
  height: number;
  sizeBytes: number;
  sha256: string;
  createdAt: string;
}

export interface ArtworkUploadUrlPayload {
  jobId: string;
  uploadUrl: string;
  storageKey: string;
  contentType: string;
  sizeBytes: number;
  expiresInSeconds: number;
}

export interface ArtworkUploadJob {
  id: string;
  movieId: string;
  status: ArtworkUploadJobStatus;
  errorMessage?: string | null;
  artwork?: Artwork | null;
  createdAt: string;
  updatedAt: string;
}

export interface FilmographyEntry {
  movieId: string;
  movieTitle: string;
  releaseYear: number;
  artworkThumbnailUrl?: string | null;
  role: CreditRole;
  characterName?: string | null;
}

export interface Person {
  id: string;
  name: string;
  biography: string;
  birthYear?: number | null;
  disciplines: PersonDiscipline[];
  archived: boolean;
  filmography?: FilmographyEntry[];
  version: number;
  createdBy: string;
  updatedBy: string;
  createdAt: string;
  updatedAt: string;
}

export type MovieCreditPerson = Pick<Person, 'id' | 'name' | 'disciplines' | 'archived'>;

export interface MovieCredit {
  id: string;
  movieId: string;
  personId: string;
  role: CreditRole;
  characterName?: string | null;
  billingOrder: number;
  person: MovieCreditPerson;
}

export interface Movie {
  id: string;
  title: string;
  synopsis: string;
  releaseYear: number;
  runtimeMinutes: number;
  genres: string[];
  rating?: number | null;
  artwork?: Artwork | null;
  credits: MovieCredit[];
  inWatchlist: boolean;
  version: number;
  createdBy: string;
  updatedBy: string;
  createdAt: string;
  updatedAt: string;
}

interface PageInfo {
  hasNextPage: boolean;
  endCursor?: string | null;
}

export interface MovieConnection {
  edges: { node: Movie; cursor: string }[];
  pageInfo: PageInfo;
  totalCount: number;
}

export interface PersonConnection {
  edges: { node: Person; cursor: string }[];
  pageInfo: PageInfo;
  totalCount: number;
}

export interface UnifiedSearchResult {
  query: string;
  movies: Movie[];
  people: Person[];
}

export interface GraphQLErrorItem {
  message: string;
  extensions?: {
    code?: string;
    referencedMovieCount?: number;
    referencedMovieTitles?: string[];
    [key: string]: unknown;
  };
}

export interface UploadTask {
  id: string;
  movieId: string;
  movieTitle: string;
  fileName: string;
  stage: 'UPLOADING' | 'PROCESSING' | 'COMPLETED' | 'FAILED' | 'CANCELLED';
  progress: number;
  loadedBytes: number;
  totalBytes: number;
  bytesPerSecond: number;
  durationMs?: number;
  error?: string;
  file: File;
  abort?: () => void;
}
