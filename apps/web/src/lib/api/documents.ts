const MOVIE_FIELDS = /* GraphQL */ `
  fragment MovieFields on Movie {
    id
    title
    synopsis
    releaseYear
    runtimeMinutes
    genres
    rating
    inWatchlist
    version
    createdBy
    updatedBy
    createdAt
    updatedAt
    artwork {
      id
      originalUrl
      thumbnailUrl
      contentType
      width
      height
      sizeBytes
      sha256
      createdAt
    }
    credits {
      id
      movieId
      personId
      role
      characterName
      billingOrder
      person {
        id
        name
        disciplines
        archived
      }
    }
  }
`;

const PERSON_FIELDS = /* GraphQL */ `
  fragment PersonFields on Person {
    id
    name
    biography
    birthYear
    disciplines
    archived
    version
    createdBy
    updatedBy
    createdAt
    updatedAt
    filmography {
      movieId
      movieTitle
      releaseYear
      artworkThumbnailUrl
      role
      characterName
    }
  }
`;

export const LIST_MOVIES_QUERY = /* GraphQL */ `
  ${MOVIE_FIELDS}
  query ListMovies(
    $first: Int = 20
    $after: String
    $genre: String
    $sortBy: MovieSortField = UPDATED_AT
    $direction: SortDirection = DESC
  ) {
    movies(first: $first, after: $after, genre: $genre, sortBy: $sortBy, direction: $direction) {
      edges {
        cursor
        node {
          ...MovieFields
        }
      }
      pageInfo {
        hasNextPage
        endCursor
      }
      totalCount
    }
  }
`;

export const GET_MOVIE_QUERY = /* GraphQL */ `
  ${MOVIE_FIELDS}
  query GetMovie($id: ID!) {
    movie(id: $id) {
      ...MovieFields
    }
  }
`;

export const LIST_PEOPLE_QUERY = /* GraphQL */ `
  ${PERSON_FIELDS}
  query ListPeople(
    $first: Int = 24
    $after: String
    $discipline: PersonDiscipline
    $includeArchived: Boolean = false
    $sortBy: PersonSortField = NAME
    $direction: SortDirection = ASC
  ) {
    people(
      first: $first
      after: $after
      discipline: $discipline
      includeArchived: $includeArchived
      sortBy: $sortBy
      direction: $direction
    ) {
      edges {
        cursor
        node {
          ...PersonFields
        }
      }
      pageInfo {
        hasNextPage
        endCursor
      }
      totalCount
    }
  }
`;

export const UNIFIED_SEARCH_QUERY = /* GraphQL */ `
  ${MOVIE_FIELDS}
  ${PERSON_FIELDS}
  query SearchCatalog($query: String!, $limit: Int = 12) {
    searchCatalog(query: $query, limit: $limit) {
      query
      movies {
        ...MovieFields
      }
      people {
        ...PersonFields
      }
    }
  }
`;

export const SEARCH_PEOPLE_FOR_CREDIT_QUERY = /* GraphQL */ `
  query SearchPeopleForCredit($query: String!, $limit: Int = 25) {
    searchCatalog(query: $query, limit: $limit) {
      people {
        id
        name
        disciplines
        archived
      }
    }
  }
`;

export const MY_WATCHLIST_QUERY = /* GraphQL */ `
  ${MOVIE_FIELDS}
  query MyWatchlist($first: Int = 50) {
    myWatchlist(first: $first) {
      ...MovieFields
    }
  }
`;

export const LOGIN_MUTATION = /* GraphQL */ `
  mutation Login($input: LoginInput!) {
    login(input: $input) {
      accessToken
      expiresInSeconds
      user {
        id
        email
        displayName
        role
        createdAt
      }
    }
  }
`;

export const REGISTER_MUTATION = /* GraphQL */ `
  mutation Register($input: RegisterInput!) {
    register(input: $input) {
      accessToken
      expiresInSeconds
      user {
        id
        email
        displayName
        role
        createdAt
      }
    }
  }
`;

export const REFRESH_SESSION_MUTATION = /* GraphQL */ `
  mutation RefreshSession {
    refreshSession {
      accessToken
      expiresInSeconds
      user {
        id
        email
        displayName
        role
        createdAt
      }
    }
  }
`;

export const LOGOUT_MUTATION = /* GraphQL */ `
  mutation Logout {
    logout
  }
`;

export const CREATE_MOVIE_MUTATION = /* GraphQL */ `
  ${MOVIE_FIELDS}
  mutation CreateMovie($input: CreateMovieInput!) {
    createMovie(input: $input) {
      ...MovieFields
    }
  }
`;

export const UPDATE_MOVIE_MUTATION = /* GraphQL */ `
  ${MOVIE_FIELDS}
  mutation UpdateMovie($id: ID!, $input: UpdateMovieInput!) {
    updateMovie(id: $id, input: $input) {
      ...MovieFields
    }
  }
`;

export const DELETE_MOVIE_MUTATION = /* GraphQL */ `
  mutation DeleteMovie($id: ID!, $expectedVersion: Int!) {
    deleteMovie(id: $id, expectedVersion: $expectedVersion) {
      id
      deleted
    }
  }
`;

export const ADD_MOVIE_CREDIT_MUTATION = /* GraphQL */ `
  mutation AddMovieCredit($movieId: ID!, $input: CreditInput!) {
    addMovieCredit(movieId: $movieId, input: $input) {
      id
      movieId
      personId
      role
      characterName
      billingOrder
      person {
        id
        name
        disciplines
        archived
      }
    }
  }
`;

export const REMOVE_MOVIE_CREDIT_MUTATION = /* GraphQL */ `
  mutation RemoveMovieCredit($movieId: ID!, $creditId: ID!) {
    removeMovieCredit(movieId: $movieId, creditId: $creditId)
  }
`;

export const CREATE_PERSON_MUTATION = /* GraphQL */ `
  ${PERSON_FIELDS}
  mutation CreatePerson($input: CreatePersonInput!) {
    createPerson(input: $input) {
      ...PersonFields
    }
  }
`;

export const UPDATE_PERSON_MUTATION = /* GraphQL */ `
  ${PERSON_FIELDS}
  mutation UpdatePerson($id: ID!, $input: UpdatePersonInput!) {
    updatePerson(id: $id, input: $input) {
      ...PersonFields
    }
  }
`;

export const DELETE_PERSON_MUTATION = /* GraphQL */ `
  mutation DeletePerson($id: ID!, $expectedVersion: Int!, $forceDetach: Boolean = false) {
    deletePerson(id: $id, expectedVersion: $expectedVersion, forceDetach: $forceDetach) {
      id
      archived
      deleted
    }
  }
`;

export const ADD_TO_WATCHLIST_MUTATION = /* GraphQL */ `
  mutation AddToWatchlist($movieId: ID!) {
    addToWatchlist(movieId: $movieId) {
      movieId
      inWatchlist
    }
  }
`;

export const REMOVE_FROM_WATCHLIST_MUTATION = /* GraphQL */ `
  mutation RemoveFromWatchlist($movieId: ID!) {
    removeFromWatchlist(movieId: $movieId) {
      movieId
      inWatchlist
    }
  }
`;

export const CREATE_ARTWORK_UPLOAD_URL_MUTATION = /* GraphQL */ `
  mutation CreateArtworkUploadUrl($input: CreateArtworkUploadUrlInput!) {
    createArtworkUploadUrl(input: $input) {
      jobId
      uploadUrl
      storageKey
      contentType
      sizeBytes
      expiresInSeconds
    }
  }
`;

export const CONFIRM_ARTWORK_UPLOAD_MUTATION = /* GraphQL */ `
  mutation ConfirmArtworkUpload($jobId: ID!) {
    confirmArtworkUpload(jobId: $jobId) {
      id
      movieId
      status
      errorMessage
      artwork {
        id
        originalUrl
        thumbnailUrl
        contentType
        width
        height
        sizeBytes
        sha256
        createdAt
      }
      createdAt
      updatedAt
    }
  }
`;

export const GET_ARTWORK_UPLOAD_JOB_QUERY = /* GraphQL */ `
  query GetArtworkUploadJob($jobId: ID!) {
    artworkUploadJob(jobId: $jobId) {
      id
      movieId
      status
      errorMessage
      artwork {
        id
        originalUrl
        thumbnailUrl
        contentType
        width
        height
        sizeBytes
        sha256
        createdAt
      }
      createdAt
      updatedAt
    }
  }
`;
