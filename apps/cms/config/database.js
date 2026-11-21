const path = require('node:path');

module.exports = {
  connection: {
    client: 'sqlite',
    connection: { filename: path.resolve('.tmp/data.db') },
    useNullAsDefault: true,
  },
};
