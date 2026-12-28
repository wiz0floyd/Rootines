-- Rootines — Tree Incentive Goals & Grove Restart
-- Forward-compatible columns on public.children with strict CHECK constraints.

ALTER TABLE public.children
  ADD COLUMN IF NOT EXISTS tree_incentive_title text NOT NULL DEFAULT ''
    CHECK (char_length(tree_incentive_title) <= 60),
  ADD COLUMN IF NOT EXISTS tree_incentive_target_stars int NOT NULL DEFAULT 20
    CHECK (tree_incentive_target_stars BETWEEN 1 AND 999),
  ADD COLUMN IF NOT EXISTS tree_grove_history jsonb NOT NULL DEFAULT '[]'::jsonb
    CHECK (
      jsonb_typeof(tree_grove_history) = 'array'
      AND jsonb_array_length(tree_grove_history) <= 50
    );
