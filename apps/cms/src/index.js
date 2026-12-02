const sampleContent = [
  {
    uid: 'api::landing-section.landing-section',
    entries: [
      { title: 'Find your next auction', body: 'Explore upcoming auctions and discover items from local sellers.', position: 1 },
      { title: 'How it works', body: 'Choose an auction, review its details and place a bid when it opens.', position: 2 },
    ],
  },
  {
    uid: 'api::featured-auction.featured-auction',
    entries: [
      { title: 'Vintage film camera', summary: 'A 35 mm camera with a prime lens and carrying case.', position: 1 },
      { title: 'Acoustic guitar', summary: 'A steel-string guitar with a solid spruce top.', position: 2 },
    ],
  },
];

module.exports = {
  async bootstrap({ strapi }) {
    const seedStore = strapi.store({ type: 'core', name: 'jamstack-demo' });
    const seedKey = { key: 'sample-content-loaded' };
    if (await seedStore.get(seedKey)) return;

    for (const { uid, entries } of sampleContent) {
      const documents = strapi.documents(uid);
      for (const entry of entries) {
        const existing = await documents.findFirst({ filters: { title: entry.title } });
        if (!existing) await documents.create({ data: entry, status: 'published' });
      }
    }
    await seedStore.set({ ...seedKey, value: true });
  },
};
