export type Maybe<T> = T | null;
export type InputMaybe<T> = Maybe<T>;
export type Exact<T extends { [key: string]: unknown }> = { [K in keyof T]: T[K] };
export type MakeOptional<T, K extends keyof T> = Omit<T, K> & { [SubKey in K]?: Maybe<T[SubKey]> };
export type MakeMaybe<T, K extends keyof T> = Omit<T, K> & { [SubKey in K]: Maybe<T[SubKey]> };
export type MakeEmpty<T extends { [key: string]: unknown }, K extends keyof T> = { [_ in K]?: never };
export type Incremental<T> = T | { [P in keyof T]?: P extends ' $fragmentName' | '__typename' ? T[P] : never };
/** All built-in and custom scalars, mapped to their actual values */
export type Scalars = {
  ID: { input: string; output: string; }
  String: { input: string; output: string; }
  Boolean: { input: boolean; output: boolean; }
  Int: { input: number; output: number; }
  Float: { input: number; output: number; }
};

export type ArchivePersonPayload = {
  __typename?: 'ArchivePersonPayload';
  archived: Scalars['Boolean']['output'];
  deleted: Scalars['Boolean']['output'];
  id: Scalars['ID']['output'];
};

export type Artwork = {
  __typename?: 'Artwork';
  contentType: Scalars['String']['output'];
  createdAt: Scalars['String']['output'];
  height: Scalars['Int']['output'];
  id: Scalars['ID']['output'];
  originalUrl: Scalars['String']['output'];
  sha256: Scalars['String']['output'];
  sizeBytes: Scalars['Int']['output'];
  thumbnailUrl: Scalars['String']['output'];
  width: Scalars['Int']['output'];
};

export type ArtworkUploadJob = {
  __typename?: 'ArtworkUploadJob';
  artwork?: Maybe<Artwork>;
  createdAt: Scalars['String']['output'];
  errorMessage?: Maybe<Scalars['String']['output']>;
  id: Scalars['ID']['output'];
  movieId: Scalars['ID']['output'];
  status: ArtworkUploadJobStatus;
  updatedAt: Scalars['String']['output'];
};

export type ArtworkUploadJobStatus =
  | 'COMPLETED'
  | 'FAILED'
  | 'PENDING_UPLOAD'
  | 'PROCESSING'
  | 'QUEUED';

export type ArtworkUploadUrlPayload = {
  __typename?: 'ArtworkUploadUrlPayload';
  contentType: Scalars['String']['output'];
  expiresInSeconds: Scalars['Int']['output'];
  jobId: Scalars['ID']['output'];
  sizeBytes: Scalars['Int']['output'];
  storageKey: Scalars['String']['output'];
  uploadUrl: Scalars['String']['output'];
};

export type AuthPayload = {
  __typename?: 'AuthPayload';
  accessToken: Scalars['String']['output'];
  expiresInSeconds: Scalars['Int']['output'];
  user: AuthUser;
};

export type AuthUser = {
  __typename?: 'AuthUser';
  createdAt: Scalars['String']['output'];
  displayName: Scalars['String']['output'];
  email: Scalars['String']['output'];
  id: Scalars['ID']['output'];
  role: Role;
};

export type CreateArtworkUploadUrlInput = {
  contentType: Scalars['String']['input'];
  fileName: Scalars['String']['input'];
  movieId: Scalars['ID']['input'];
  sizeBytes: Scalars['Int']['input'];
};

export type CreateMovieInput = {
  credits?: InputMaybe<Array<CreditInput>>;
  genres: Array<Scalars['String']['input']>;
  rating?: InputMaybe<Scalars['Float']['input']>;
  releaseYear: Scalars['Int']['input'];
  runtimeMinutes: Scalars['Int']['input'];
  synopsis: Scalars['String']['input'];
  title: Scalars['String']['input'];
};

export type CreatePersonInput = {
  biography: Scalars['String']['input'];
  birthYear?: InputMaybe<Scalars['Int']['input']>;
  disciplines: Array<PersonDiscipline>;
  name: Scalars['String']['input'];
};

export type CreditInput = {
  billingOrder?: InputMaybe<Scalars['Int']['input']>;
  characterName?: InputMaybe<Scalars['String']['input']>;
  personId: Scalars['ID']['input'];
  role: CreditRole;
};

export type CreditRole =
  | 'ACTOR'
  | 'CINEMATOGRAPHER'
  | 'DIRECTOR'
  | 'PRODUCER'
  | 'WRITER';

export type DeleteMoviePayload = {
  __typename?: 'DeleteMoviePayload';
  deleted: Scalars['Boolean']['output'];
  id: Scalars['ID']['output'];
};

export type FilmographyEntry = {
  __typename?: 'FilmographyEntry';
  artworkThumbnailUrl?: Maybe<Scalars['String']['output']>;
  characterName?: Maybe<Scalars['String']['output']>;
  movieId: Scalars['ID']['output'];
  movieTitle: Scalars['String']['output'];
  releaseYear: Scalars['Int']['output'];
  role: CreditRole;
};

export type LoginInput = {
  email: Scalars['String']['input'];
  password: Scalars['String']['input'];
};

export type Movie = {
  __typename?: 'Movie';
  artwork?: Maybe<Artwork>;
  createdAt: Scalars['String']['output'];
  createdBy: Scalars['String']['output'];
  credits: Array<MovieCredit>;
  genres: Array<Scalars['String']['output']>;
  id: Scalars['ID']['output'];
  inWatchlist: Scalars['Boolean']['output'];
  rating?: Maybe<Scalars['Float']['output']>;
  releaseYear: Scalars['Int']['output'];
  runtimeMinutes: Scalars['Int']['output'];
  synopsis: Scalars['String']['output'];
  title: Scalars['String']['output'];
  updatedAt: Scalars['String']['output'];
  updatedBy: Scalars['String']['output'];
  version: Scalars['Int']['output'];
};

export type MovieConnection = {
  __typename?: 'MovieConnection';
  edges: Array<MovieEdge>;
  pageInfo: PageInfo;
  totalCount: Scalars['Int']['output'];
};

export type MovieCredit = {
  __typename?: 'MovieCredit';
  billingOrder: Scalars['Int']['output'];
  characterName?: Maybe<Scalars['String']['output']>;
  id: Scalars['ID']['output'];
  movieId: Scalars['ID']['output'];
  person: Person;
  personId: Scalars['ID']['output'];
  role: CreditRole;
};

export type MovieEdge = {
  __typename?: 'MovieEdge';
  cursor: Scalars['String']['output'];
  node: Movie;
};

export type MovieSortField =
  | 'RATING'
  | 'RELEASE_YEAR'
  | 'TITLE'
  | 'UPDATED_AT';

export type Mutation = {
  __typename?: 'Mutation';
  addMovieCredit: MovieCredit;
  addToWatchlist: WatchlistPayload;
  confirmArtworkUpload: ArtworkUploadJob;
  createArtworkUploadUrl: ArtworkUploadUrlPayload;
  createMovie: Movie;
  createPerson: Person;
  deleteMovie: DeleteMoviePayload;
  deletePerson: ArchivePersonPayload;
  login: AuthPayload;
  logout: Scalars['Boolean']['output'];
  refreshSession: AuthPayload;
  register: AuthPayload;
  removeFromWatchlist: WatchlistPayload;
  removeMovieCredit: Scalars['Boolean']['output'];
  updateMovie: Movie;
  updatePerson: Person;
};


export type MutationAddMovieCreditArgs = {
  input: CreditInput;
  movieId: Scalars['ID']['input'];
};


export type MutationAddToWatchlistArgs = {
  movieId: Scalars['ID']['input'];
};


export type MutationConfirmArtworkUploadArgs = {
  jobId: Scalars['ID']['input'];
};


export type MutationCreateArtworkUploadUrlArgs = {
  input: CreateArtworkUploadUrlInput;
};


export type MutationCreateMovieArgs = {
  input: CreateMovieInput;
};


export type MutationCreatePersonArgs = {
  input: CreatePersonInput;
};


export type MutationDeleteMovieArgs = {
  expectedVersion: Scalars['Int']['input'];
  id: Scalars['ID']['input'];
};


export type MutationDeletePersonArgs = {
  expectedVersion: Scalars['Int']['input'];
  forceDetach?: InputMaybe<Scalars['Boolean']['input']>;
  id: Scalars['ID']['input'];
};


export type MutationLoginArgs = {
  input: LoginInput;
};


export type MutationRegisterArgs = {
  input: RegisterInput;
};


export type MutationRemoveFromWatchlistArgs = {
  movieId: Scalars['ID']['input'];
};


export type MutationRemoveMovieCreditArgs = {
  creditId: Scalars['ID']['input'];
  movieId: Scalars['ID']['input'];
};


export type MutationUpdateMovieArgs = {
  id: Scalars['ID']['input'];
  input: UpdateMovieInput;
};


export type MutationUpdatePersonArgs = {
  id: Scalars['ID']['input'];
  input: UpdatePersonInput;
};

export type PageInfo = {
  __typename?: 'PageInfo';
  endCursor?: Maybe<Scalars['String']['output']>;
  hasNextPage: Scalars['Boolean']['output'];
};

export type Person = {
  __typename?: 'Person';
  archived: Scalars['Boolean']['output'];
  biography: Scalars['String']['output'];
  birthYear?: Maybe<Scalars['Int']['output']>;
  createdAt: Scalars['String']['output'];
  createdBy: Scalars['String']['output'];
  disciplines: Array<PersonDiscipline>;
  filmography: Array<FilmographyEntry>;
  id: Scalars['ID']['output'];
  name: Scalars['String']['output'];
  updatedAt: Scalars['String']['output'];
  updatedBy: Scalars['String']['output'];
  version: Scalars['Int']['output'];
};

export type PersonConnection = {
  __typename?: 'PersonConnection';
  edges: Array<PersonEdge>;
  pageInfo: PageInfo;
  totalCount: Scalars['Int']['output'];
};

export type PersonDiscipline =
  | 'CAST'
  | 'CREATOR';

export type PersonEdge = {
  __typename?: 'PersonEdge';
  cursor: Scalars['String']['output'];
  node: Person;
};

export type PersonSortField =
  | 'NAME'
  | 'UPDATED_AT';

export type Query = {
  __typename?: 'Query';
  artworkUploadJob?: Maybe<ArtworkUploadJob>;
  me?: Maybe<AuthUser>;
  movie?: Maybe<Movie>;
  movies: MovieConnection;
  myWatchlist: Array<Movie>;
  people: PersonConnection;
  person?: Maybe<Person>;
  searchCatalog: UnifiedSearchResult;
};


export type QueryArtworkUploadJobArgs = {
  jobId: Scalars['ID']['input'];
};


export type QueryMovieArgs = {
  id: Scalars['ID']['input'];
};


export type QueryMoviesArgs = {
  after?: InputMaybe<Scalars['String']['input']>;
  direction?: InputMaybe<SortDirection>;
  first?: InputMaybe<Scalars['Int']['input']>;
  genre?: InputMaybe<Scalars['String']['input']>;
  maxYear?: InputMaybe<Scalars['Int']['input']>;
  minYear?: InputMaybe<Scalars['Int']['input']>;
  sortBy?: InputMaybe<MovieSortField>;
};


export type QueryMyWatchlistArgs = {
  first?: InputMaybe<Scalars['Int']['input']>;
};


export type QueryPeopleArgs = {
  after?: InputMaybe<Scalars['String']['input']>;
  direction?: InputMaybe<SortDirection>;
  discipline?: InputMaybe<PersonDiscipline>;
  first?: InputMaybe<Scalars['Int']['input']>;
  includeArchived?: InputMaybe<Scalars['Boolean']['input']>;
  sortBy?: InputMaybe<PersonSortField>;
};


export type QueryPersonArgs = {
  id: Scalars['ID']['input'];
};


export type QuerySearchCatalogArgs = {
  limit?: InputMaybe<Scalars['Int']['input']>;
  query: Scalars['String']['input'];
};

export type RegisterInput = {
  displayName: Scalars['String']['input'];
  email: Scalars['String']['input'];
  password: Scalars['String']['input'];
};

export type Role =
  | 'ADMIN'
  | 'CURATOR'
  | 'VIEWER';

export type SortDirection =
  | 'ASC'
  | 'DESC';

export type UnifiedSearchResult = {
  __typename?: 'UnifiedSearchResult';
  movies: Array<Movie>;
  people: Array<Person>;
  query: Scalars['String']['output'];
};

export type UpdateMovieInput = {
  expectedVersion: Scalars['Int']['input'];
  genres: Array<Scalars['String']['input']>;
  rating?: InputMaybe<Scalars['Float']['input']>;
  releaseYear: Scalars['Int']['input'];
  runtimeMinutes: Scalars['Int']['input'];
  synopsis: Scalars['String']['input'];
  title: Scalars['String']['input'];
};

export type UpdatePersonInput = {
  biography: Scalars['String']['input'];
  birthYear?: InputMaybe<Scalars['Int']['input']>;
  disciplines: Array<PersonDiscipline>;
  expectedVersion: Scalars['Int']['input'];
  name: Scalars['String']['input'];
};

export type WatchlistPayload = {
  __typename?: 'WatchlistPayload';
  inWatchlist: Scalars['Boolean']['output'];
  movieId: Scalars['ID']['output'];
};

export type MovieFieldsFragment = { __typename?: 'Movie', id: string, title: string, synopsis: string, releaseYear: number, runtimeMinutes: number, genres: Array<string>, rating?: number | null, inWatchlist: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, artwork?: { __typename?: 'Artwork', id: string, originalUrl: string, thumbnailUrl: string, contentType: string, width: number, height: number, sizeBytes: number, sha256: string, createdAt: string } | null, credits: Array<{ __typename?: 'MovieCredit', id: string, movieId: string, personId: string, role: CreditRole, characterName?: string | null, billingOrder: number, person: { __typename?: 'Person', id: string, name: string, disciplines: Array<PersonDiscipline>, archived: boolean } }> };

export type PersonFieldsFragment = { __typename?: 'Person', id: string, name: string, biography: string, birthYear?: number | null, disciplines: Array<PersonDiscipline>, archived: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, filmography: Array<{ __typename?: 'FilmographyEntry', movieId: string, movieTitle: string, releaseYear: number, artworkThumbnailUrl?: string | null, role: CreditRole, characterName?: string | null }> };

export type ListMoviesQueryVariables = Exact<{
  first?: InputMaybe<Scalars['Int']['input']>;
  after?: InputMaybe<Scalars['String']['input']>;
  genre?: InputMaybe<Scalars['String']['input']>;
  sortBy?: InputMaybe<MovieSortField>;
  direction?: InputMaybe<SortDirection>;
}>;


export type ListMoviesQuery = { __typename?: 'Query', movies: { __typename?: 'MovieConnection', totalCount: number, edges: Array<{ __typename?: 'MovieEdge', cursor: string, node: { __typename?: 'Movie', id: string, title: string, synopsis: string, releaseYear: number, runtimeMinutes: number, genres: Array<string>, rating?: number | null, inWatchlist: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, artwork?: { __typename?: 'Artwork', id: string, originalUrl: string, thumbnailUrl: string, contentType: string, width: number, height: number, sizeBytes: number, sha256: string, createdAt: string } | null, credits: Array<{ __typename?: 'MovieCredit', id: string, movieId: string, personId: string, role: CreditRole, characterName?: string | null, billingOrder: number, person: { __typename?: 'Person', id: string, name: string, disciplines: Array<PersonDiscipline>, archived: boolean } }> } }>, pageInfo: { __typename?: 'PageInfo', hasNextPage: boolean, endCursor?: string | null } } };

export type GetMovieQueryVariables = Exact<{
  id: Scalars['ID']['input'];
}>;


export type GetMovieQuery = { __typename?: 'Query', movie?: { __typename?: 'Movie', id: string, title: string, synopsis: string, releaseYear: number, runtimeMinutes: number, genres: Array<string>, rating?: number | null, inWatchlist: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, artwork?: { __typename?: 'Artwork', id: string, originalUrl: string, thumbnailUrl: string, contentType: string, width: number, height: number, sizeBytes: number, sha256: string, createdAt: string } | null, credits: Array<{ __typename?: 'MovieCredit', id: string, movieId: string, personId: string, role: CreditRole, characterName?: string | null, billingOrder: number, person: { __typename?: 'Person', id: string, name: string, disciplines: Array<PersonDiscipline>, archived: boolean } }> } | null };

export type ListPeopleQueryVariables = Exact<{
  first?: InputMaybe<Scalars['Int']['input']>;
  after?: InputMaybe<Scalars['String']['input']>;
  discipline?: InputMaybe<PersonDiscipline>;
  includeArchived?: InputMaybe<Scalars['Boolean']['input']>;
  sortBy?: InputMaybe<PersonSortField>;
  direction?: InputMaybe<SortDirection>;
}>;


export type ListPeopleQuery = { __typename?: 'Query', people: { __typename?: 'PersonConnection', totalCount: number, edges: Array<{ __typename?: 'PersonEdge', cursor: string, node: { __typename?: 'Person', id: string, name: string, biography: string, birthYear?: number | null, disciplines: Array<PersonDiscipline>, archived: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, filmography: Array<{ __typename?: 'FilmographyEntry', movieId: string, movieTitle: string, releaseYear: number, artworkThumbnailUrl?: string | null, role: CreditRole, characterName?: string | null }> } }>, pageInfo: { __typename?: 'PageInfo', hasNextPage: boolean, endCursor?: string | null } } };

export type SearchCatalogQueryVariables = Exact<{
  query: Scalars['String']['input'];
  limit?: InputMaybe<Scalars['Int']['input']>;
}>;


export type SearchCatalogQuery = { __typename?: 'Query', searchCatalog: { __typename?: 'UnifiedSearchResult', query: string, movies: Array<{ __typename?: 'Movie', id: string, title: string, synopsis: string, releaseYear: number, runtimeMinutes: number, genres: Array<string>, rating?: number | null, inWatchlist: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, artwork?: { __typename?: 'Artwork', id: string, originalUrl: string, thumbnailUrl: string, contentType: string, width: number, height: number, sizeBytes: number, sha256: string, createdAt: string } | null, credits: Array<{ __typename?: 'MovieCredit', id: string, movieId: string, personId: string, role: CreditRole, characterName?: string | null, billingOrder: number, person: { __typename?: 'Person', id: string, name: string, disciplines: Array<PersonDiscipline>, archived: boolean } }> }>, people: Array<{ __typename?: 'Person', id: string, name: string, biography: string, birthYear?: number | null, disciplines: Array<PersonDiscipline>, archived: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, filmography: Array<{ __typename?: 'FilmographyEntry', movieId: string, movieTitle: string, releaseYear: number, artworkThumbnailUrl?: string | null, role: CreditRole, characterName?: string | null }> }> } };

export type SearchPeopleForCreditQueryVariables = Exact<{
  query: Scalars['String']['input'];
  limit?: InputMaybe<Scalars['Int']['input']>;
}>;


export type SearchPeopleForCreditQuery = { __typename?: 'Query', searchCatalog: { __typename?: 'UnifiedSearchResult', people: Array<{ __typename?: 'Person', id: string, name: string, disciplines: Array<PersonDiscipline>, archived: boolean }> } };

export type MyWatchlistQueryVariables = Exact<{
  first?: InputMaybe<Scalars['Int']['input']>;
}>;


export type MyWatchlistQuery = { __typename?: 'Query', myWatchlist: Array<{ __typename?: 'Movie', id: string, title: string, synopsis: string, releaseYear: number, runtimeMinutes: number, genres: Array<string>, rating?: number | null, inWatchlist: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, artwork?: { __typename?: 'Artwork', id: string, originalUrl: string, thumbnailUrl: string, contentType: string, width: number, height: number, sizeBytes: number, sha256: string, createdAt: string } | null, credits: Array<{ __typename?: 'MovieCredit', id: string, movieId: string, personId: string, role: CreditRole, characterName?: string | null, billingOrder: number, person: { __typename?: 'Person', id: string, name: string, disciplines: Array<PersonDiscipline>, archived: boolean } }> }> };

export type LoginMutationVariables = Exact<{
  input: LoginInput;
}>;


export type LoginMutation = { __typename?: 'Mutation', login: { __typename?: 'AuthPayload', accessToken: string, expiresInSeconds: number, user: { __typename?: 'AuthUser', id: string, email: string, displayName: string, role: Role, createdAt: string } } };

export type RegisterMutationVariables = Exact<{
  input: RegisterInput;
}>;


export type RegisterMutation = { __typename?: 'Mutation', register: { __typename?: 'AuthPayload', accessToken: string, expiresInSeconds: number, user: { __typename?: 'AuthUser', id: string, email: string, displayName: string, role: Role, createdAt: string } } };

export type RefreshSessionMutationVariables = Exact<{ [key: string]: never; }>;


export type RefreshSessionMutation = { __typename?: 'Mutation', refreshSession: { __typename?: 'AuthPayload', accessToken: string, expiresInSeconds: number, user: { __typename?: 'AuthUser', id: string, email: string, displayName: string, role: Role, createdAt: string } } };

export type LogoutMutationVariables = Exact<{ [key: string]: never; }>;


export type LogoutMutation = { __typename?: 'Mutation', logout: boolean };

export type CreateMovieMutationVariables = Exact<{
  input: CreateMovieInput;
}>;


export type CreateMovieMutation = { __typename?: 'Mutation', createMovie: { __typename?: 'Movie', id: string, title: string, synopsis: string, releaseYear: number, runtimeMinutes: number, genres: Array<string>, rating?: number | null, inWatchlist: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, artwork?: { __typename?: 'Artwork', id: string, originalUrl: string, thumbnailUrl: string, contentType: string, width: number, height: number, sizeBytes: number, sha256: string, createdAt: string } | null, credits: Array<{ __typename?: 'MovieCredit', id: string, movieId: string, personId: string, role: CreditRole, characterName?: string | null, billingOrder: number, person: { __typename?: 'Person', id: string, name: string, disciplines: Array<PersonDiscipline>, archived: boolean } }> } };

export type UpdateMovieMutationVariables = Exact<{
  id: Scalars['ID']['input'];
  input: UpdateMovieInput;
}>;


export type UpdateMovieMutation = { __typename?: 'Mutation', updateMovie: { __typename?: 'Movie', id: string, title: string, synopsis: string, releaseYear: number, runtimeMinutes: number, genres: Array<string>, rating?: number | null, inWatchlist: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, artwork?: { __typename?: 'Artwork', id: string, originalUrl: string, thumbnailUrl: string, contentType: string, width: number, height: number, sizeBytes: number, sha256: string, createdAt: string } | null, credits: Array<{ __typename?: 'MovieCredit', id: string, movieId: string, personId: string, role: CreditRole, characterName?: string | null, billingOrder: number, person: { __typename?: 'Person', id: string, name: string, disciplines: Array<PersonDiscipline>, archived: boolean } }> } };

export type DeleteMovieMutationVariables = Exact<{
  id: Scalars['ID']['input'];
  expectedVersion: Scalars['Int']['input'];
}>;


export type DeleteMovieMutation = { __typename?: 'Mutation', deleteMovie: { __typename?: 'DeleteMoviePayload', id: string, deleted: boolean } };

export type AddMovieCreditMutationVariables = Exact<{
  movieId: Scalars['ID']['input'];
  input: CreditInput;
}>;


export type AddMovieCreditMutation = { __typename?: 'Mutation', addMovieCredit: { __typename?: 'MovieCredit', id: string, movieId: string, personId: string, role: CreditRole, characterName?: string | null, billingOrder: number, person: { __typename?: 'Person', id: string, name: string, disciplines: Array<PersonDiscipline>, archived: boolean } } };

export type RemoveMovieCreditMutationVariables = Exact<{
  movieId: Scalars['ID']['input'];
  creditId: Scalars['ID']['input'];
}>;


export type RemoveMovieCreditMutation = { __typename?: 'Mutation', removeMovieCredit: boolean };

export type CreatePersonMutationVariables = Exact<{
  input: CreatePersonInput;
}>;


export type CreatePersonMutation = { __typename?: 'Mutation', createPerson: { __typename?: 'Person', id: string, name: string, biography: string, birthYear?: number | null, disciplines: Array<PersonDiscipline>, archived: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, filmography: Array<{ __typename?: 'FilmographyEntry', movieId: string, movieTitle: string, releaseYear: number, artworkThumbnailUrl?: string | null, role: CreditRole, characterName?: string | null }> } };

export type UpdatePersonMutationVariables = Exact<{
  id: Scalars['ID']['input'];
  input: UpdatePersonInput;
}>;


export type UpdatePersonMutation = { __typename?: 'Mutation', updatePerson: { __typename?: 'Person', id: string, name: string, biography: string, birthYear?: number | null, disciplines: Array<PersonDiscipline>, archived: boolean, version: number, createdBy: string, updatedBy: string, createdAt: string, updatedAt: string, filmography: Array<{ __typename?: 'FilmographyEntry', movieId: string, movieTitle: string, releaseYear: number, artworkThumbnailUrl?: string | null, role: CreditRole, characterName?: string | null }> } };

export type DeletePersonMutationVariables = Exact<{
  id: Scalars['ID']['input'];
  expectedVersion: Scalars['Int']['input'];
  forceDetach?: InputMaybe<Scalars['Boolean']['input']>;
}>;


export type DeletePersonMutation = { __typename?: 'Mutation', deletePerson: { __typename?: 'ArchivePersonPayload', id: string, archived: boolean, deleted: boolean } };

export type AddToWatchlistMutationVariables = Exact<{
  movieId: Scalars['ID']['input'];
}>;


export type AddToWatchlistMutation = { __typename?: 'Mutation', addToWatchlist: { __typename?: 'WatchlistPayload', movieId: string, inWatchlist: boolean } };

export type RemoveFromWatchlistMutationVariables = Exact<{
  movieId: Scalars['ID']['input'];
}>;


export type RemoveFromWatchlistMutation = { __typename?: 'Mutation', removeFromWatchlist: { __typename?: 'WatchlistPayload', movieId: string, inWatchlist: boolean } };

export type CreateArtworkUploadUrlMutationVariables = Exact<{
  input: CreateArtworkUploadUrlInput;
}>;


export type CreateArtworkUploadUrlMutation = { __typename?: 'Mutation', createArtworkUploadUrl: { __typename?: 'ArtworkUploadUrlPayload', jobId: string, uploadUrl: string, storageKey: string, contentType: string, sizeBytes: number, expiresInSeconds: number } };

export type ConfirmArtworkUploadMutationVariables = Exact<{
  jobId: Scalars['ID']['input'];
}>;


export type ConfirmArtworkUploadMutation = { __typename?: 'Mutation', confirmArtworkUpload: { __typename?: 'ArtworkUploadJob', id: string, movieId: string, status: ArtworkUploadJobStatus, errorMessage?: string | null, createdAt: string, updatedAt: string, artwork?: { __typename?: 'Artwork', id: string, originalUrl: string, thumbnailUrl: string, contentType: string, width: number, height: number, sizeBytes: number, sha256: string, createdAt: string } | null } };

export type GetArtworkUploadJobQueryVariables = Exact<{
  jobId: Scalars['ID']['input'];
}>;


export type GetArtworkUploadJobQuery = { __typename?: 'Query', artworkUploadJob?: { __typename?: 'ArtworkUploadJob', id: string, movieId: string, status: ArtworkUploadJobStatus, errorMessage?: string | null, createdAt: string, updatedAt: string, artwork?: { __typename?: 'Artwork', id: string, originalUrl: string, thumbnailUrl: string, contentType: string, width: number, height: number, sizeBytes: number, sha256: string, createdAt: string } | null } | null };
