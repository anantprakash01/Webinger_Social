import { useQuery } from '@tanstack/react-query';
import { api } from '@/api/client';

export const categoryKeys = { counts: ['creators', 'categories'] as const };

/** Creator counts per platform / niche / city (GET /creators/categories), for category links. */
export const useCreatorCategories = () => useQuery({ queryKey: categoryKeys.counts, queryFn: () => api.creators.categories(), staleTime: 5 * 60_000 });
