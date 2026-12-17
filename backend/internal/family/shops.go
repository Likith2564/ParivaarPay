package family

import (
	"context"
	"errors"
	"strings"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/platform/ids"
)

const shopCols = `id, family_id, for_member_id, vpa, payee_name, local_label, is_merchant, created_at`

func scanShop(row pgx.Row) (Shop, error) {
	var s Shop
	err := row.Scan(&s.ID, &s.FamilyID, &s.ForMemberID, &s.VPA, &s.PayeeName, &s.LocalLabel, &s.IsMerchant, &s.CreatedAt)
	return s, err
}

func cleanOptString(p *string, max int) *string {
	if p == nil {
		return nil
	}
	v := strings.TrimSpace(*p)
	if len([]rune(v)) > max {
		v = string([]rune(v)[:max])
	}
	if v == "" {
		return nil
	}
	return &v
}

// CreateShop adds a saved payee for a family member (admin only, D-17).
func (s *Service) CreateShop(ctx context.Context, actor Actor, in CreateShopInput) (Shop, error) {
	forMemberID, err := uuid.Parse(in.ForMemberID)
	if err != nil {
		return Shop{}, apperr.Field("forMemberId", "must be a valid member id")
	}
	vpa := strings.TrimSpace(in.VPA)
	if !ValidVPA(vpa) {
		return Shop{}, apperr.Field("vpa", "must be a valid UPI ID like name@bank")
	}
	if len([]rune(deref(in.PayeeName))) > 100 || len([]rune(deref(in.LocalLabel))) > 100 {
		return Shop{}, apperr.Invalid("payeeName and localLabel must be at most 100 characters")
	}

	var exists int
	err = s.Pool.QueryRow(ctx, `
		SELECT count(*) FROM members
		WHERE id = $1 AND family_id = $2 AND status IN ('ACTIVE', 'PENDING_CONFIRMATION')`,
		forMemberID, actor.FamilyID).Scan(&exists)
	if err != nil {
		return Shop{}, err
	}
	if exists == 0 {
		return Shop{}, apperr.NotFound("MEMBER_NOT_FOUND", "Member not found")
	}

	shop, err := scanShop(s.Pool.QueryRow(ctx, `
		INSERT INTO shops (id, family_id, for_member_id, vpa, payee_name, local_label, is_merchant)
		VALUES ($1, $2, $3, $4, $5, $6, $7)
		RETURNING `+shopCols,
		ids.New(), actor.FamilyID, forMemberID, vpa, cleanOptString(in.PayeeName, 100), cleanOptString(in.LocalLabel, 100), in.IsMerchant))
	if isUniqueViolation(err) {
		return Shop{}, apperr.Conflict("SHOP_EXISTS", "This UPI ID is already saved for that member")
	}
	return shop, err
}

// ListShops returns saved shops in the family, optionally filtered by member.
func (s *Service) ListShops(ctx context.Context, familyID uuid.UUID, forMemberID *uuid.UUID) ([]Shop, error) {
	var rows pgx.Rows
	var err error
	if forMemberID != nil {
		rows, err = s.Pool.Query(ctx, `
			SELECT `+shopCols+` FROM shops
			WHERE family_id = $1 AND for_member_id = $2
			ORDER BY created_at ASC`, familyID, *forMemberID)
	} else {
		rows, err = s.Pool.Query(ctx, `
			SELECT `+shopCols+` FROM shops
			WHERE family_id = $1
			ORDER BY created_at ASC`, familyID)
	}
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Shop{}
	for rows.Next() {
		sh, err := scanShop(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, sh)
	}
	return out, rows.Err()
}

// UpdateShop edits a saved shop (admin only, enforced by handler).
func (s *Service) UpdateShop(ctx context.Context, actor Actor, shopID uuid.UUID, in UpdateShopInput) (Shop, error) {
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return Shop{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	sh, err := scanShop(tx.QueryRow(ctx, `SELECT `+shopCols+` FROM shops WHERE id = $1 AND family_id = $2 FOR UPDATE`, shopID, actor.FamilyID))
	if errors.Is(err, pgx.ErrNoRows) {
		return Shop{}, apperr.NotFound("SHOP_NOT_FOUND", "Shop not found")
	}
	if err != nil {
		return Shop{}, err
	}
	if in.VPA != nil {
		v := strings.TrimSpace(*in.VPA)
		if !ValidVPA(v) {
			return Shop{}, apperr.Field("vpa", "must be a valid UPI ID like name@bank")
		}
		sh.VPA = v
	}
	if in.PayeeName != nil {
		if len([]rune(*in.PayeeName)) > 100 {
			return Shop{}, apperr.Field("payeeName", "must be at most 100 characters")
		}
		sh.PayeeName = cleanOptString(in.PayeeName, 100)
	}
	if in.LocalLabel != nil {
		if len([]rune(*in.LocalLabel)) > 100 {
			return Shop{}, apperr.Field("localLabel", "must be at most 100 characters")
		}
		sh.LocalLabel = cleanOptString(in.LocalLabel, 100)
	}
	if in.IsMerchant != nil {
		sh.IsMerchant = in.IsMerchant
	}
	_, err = tx.Exec(ctx, `
		UPDATE shops SET vpa = $1, payee_name = $2, local_label = $3, is_merchant = $4 WHERE id = $5`,
		sh.VPA, sh.PayeeName, sh.LocalLabel, sh.IsMerchant, shopID)
	if isUniqueViolation(err) {
		return Shop{}, apperr.Conflict("SHOP_EXISTS", "This UPI ID is already saved for that member")
	}
	if err != nil {
		return Shop{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return Shop{}, err
	}
	return sh, nil
}

// DeleteShop removes a saved shop (admin only, enforced by handler).
func (s *Service) DeleteShop(ctx context.Context, actor Actor, shopID uuid.UUID) error {
	tag, err := s.Pool.Exec(ctx, `DELETE FROM shops WHERE id = $1 AND family_id = $2`, shopID, actor.FamilyID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() == 0 {
		return apperr.NotFound("SHOP_NOT_FOUND", "Shop not found")
	}
	return nil
}

func deref(p *string) string {
	if p == nil {
		return ""
	}
	return *p
}
