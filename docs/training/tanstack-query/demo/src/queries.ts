import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { fetchAuction, fetchAuctions, placeBid } from './fakeApi';

// Query keys identify each piece of server data in the cache.
// ['auctions'] is the list; ['auctions', 2] is auction 2. Invalidating ['auctions'] marks both as stale.
export const auctionKeys = {
  all: ['auctions'] as const,
  detail: (id: number) => ['auctions', id] as const,
};

export function useAuctions() {
  return useQuery({
    queryKey: auctionKeys.all,
    queryFn: fetchAuctions,
    refetchInterval: 4000, // poll every 4 s; in the real app WebSocket would push changes instead
  });
}

export function useAuction(id: number) {
  return useQuery({
    queryKey: auctionKeys.detail(id),
    queryFn: () => fetchAuction(id),
  });
}

export function usePlaceBid(id: number) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (amount: number) => placeBid(id, amount),
    // On success, put the updated auction straight into the cache.
    onSuccess: (updated) => {
      queryClient.setQueryData(auctionKeys.detail(id), updated);
    },
    // Success or error, refetch everything under ['auctions']: if another bidder was faster,
    // the room shows the new price right after the error.
    onSettled: () => queryClient.invalidateQueries({ queryKey: auctionKeys.all }),
  });
}
