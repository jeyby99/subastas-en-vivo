const assert = require('node:assert/strict');
const { test } = require('node:test');
const database = require('../config/database');

// The same helpers that Strapi gives to its configuration files.
const withVariables = (variables) => {
  const env = (name, fallback) => variables[name] ?? fallback;
  env.int = (name, fallback) => Number(env(name, fallback));
  env.bool = (name, fallback) => (name in variables ? variables[name] === 'true' : fallback);
  return database({ env }).connection;
};
const server = {
  DATABASE_HOST: 'db.example.test',
  DATABASE_NAME: 'cms',
  DATABASE_USERNAME: 'cms_user',
  DATABASE_PASSWORD: 'for-this-test',
};

test('uses SQLite when there is no PostgreSQL server', () => {
  for (const variables of [{}, { DATABASE_HOST: '' }]) {
    assert.equal(withVariables(variables).client, 'sqlite');
  }
});

test('uses PostgreSQL when its server is set', () => {
  const { client, connection } = withVariables(server);
  assert.equal(client, 'postgres');
  assert.deepEqual(connection, {
    host: 'db.example.test',
    port: 5432,
    database: 'cms',
    user: 'cms_user',
    password: 'for-this-test',
    ssl: false,
  });
});

test('checks the certificate of the server when SSL is on', () => {
  const { connection } = withVariables({ ...server, DATABASE_PORT: '6432', DATABASE_SSL: 'true' });
  assert.equal(connection.port, 6432);
  assert.deepEqual(connection.ssl, { rejectUnauthorized: true });
});

test('stops when DATABASE_SSL is not true or false, instead of connecting without encryption', () => {
  for (const value of ['1', 'True', 'yes', ' true']) {
    assert.throws(() => withVariables({ ...server, DATABASE_SSL: value }), /DATABASE_SSL/);
  }
  for (const value of ['', 'false']) {
    assert.equal(withVariables({ ...server, DATABASE_SSL: value }).connection.ssl, false);
  }
});

test('stops, without showing any value, when the settings are not complete', () => {
  for (const name of ['DATABASE_NAME', 'DATABASE_USERNAME', 'DATABASE_PASSWORD']) {
    assert.throws(() => withVariables({ ...server, [name]: '' }), (error) => {
      assert.match(error.message, new RegExp(name));
      assert.doesNotMatch(error.message, /for-this-test/);
      return true;
    });
  }
});
