const path = require('node:path');

const sqlite = {
  client: 'sqlite',
  connection: { filename: path.resolve('.tmp/data.db') },
  useNullAsDefault: true,
};

// GPW-69: PostgreSQL when DATABASE_HOST is set, and SQLite without it. If a setting is missing it stops:
// with SQLite instead, a server would look empty and lose its content with the next deployment.
const postgres = (env) => {
  const required = (name) => {
    const value = env(name);
    if (!value) throw new Error(`DATABASE_HOST is set, but ${name} is missing (apps/cms/README.md)`);
    return value;
  };
  // Strapi reads any other value, such as "1" or "True", as false: the connection would not be encrypted.
  if (!['', 'true', 'false'].includes(env('DATABASE_SSL', ''))) {
    throw new Error('DATABASE_SSL must be true or false (apps/cms/README.md)');
  }
  return {
    client: 'postgres',
    connection: {
      host: env('DATABASE_HOST'),
      port: env.int('DATABASE_PORT', 5432),
      database: required('DATABASE_NAME'),
      user: required('DATABASE_USERNAME'),
      password: required('DATABASE_PASSWORD'),
      ssl: env.bool('DATABASE_SSL', false) && { rejectUnauthorized: true },
    },
  };
};

module.exports = ({ env }) => ({ connection: env('DATABASE_HOST') ? postgres(env) : sqlite });
